/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package studio.driver.fs;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Specifications: detecting a device by its partition, for the machines where libusb is not available. */
class PartitionWatcherTest {

    private final List<String> events = new ArrayList<>();
    private final Set<String> devices = new HashSet<>();
    private List<String> mounted;
    private volatile String identity = "#1";
    private PartitionWatcher watcher;

    @BeforeEach
    void build() {
        mounted = new ArrayList<>(List.of("/", "/home"));
        watcher = new PartitionWatcher(() -> {
            if (mounted == null) {
                throw new IllegalStateException("cannot list volumes");
            }
            return mounted;
        }, path -> devices.contains(path) ? Optional.of(path + identity) : Optional.empty(), path -> events.add("+" + path), () -> events.add("-"));
    }

    @Test
    @DisplayName("a device is announced once, then once more after it has been away")
    void plugUnplugReplug() {
        watcher.look();
        assertEquals(List.of(), events);

        mounted.add("/media/a");
        devices.add("/media/a");
        watcher.look();
        watcher.look();
        assertEquals(List.of("+/media/a"), events);

        devices.clear();
        watcher.look();
        assertEquals(List.of("+/media/a"), events, "one failed look is not an absence");
        watcher.look();
        assertEquals(List.of("+/media/a", "-"), events);

        devices.add("/media/a");
        watcher.look();
        assertEquals(List.of("+/media/a", "-", "+/media/a"), events);
    }

    @Test
    @DisplayName("a second device does not take the place of the first")
    void twoDevices() {
        mounted.add("/media/b");
        devices.add("/media/b");
        watcher.look();
        mounted.add(0, "/media/a");
        devices.add("/media/a");
        watcher.look();
        assertEquals(List.of("+/media/b"), events);

        devices.remove("/media/b");
        watcher.look();
        watcher.look();
        assertEquals(List.of("+/media/b", "-", "+/media/a"), events);
    }

    @Test
    @DisplayName("a failure to list volumes neither stops the search nor withdraws the device")
    void transientFailure() {
        List<String> before = mounted;
        mounted = null;
        watcher.look();

        mounted = before;
        mounted.add("/media/a");
        devices.add("/media/a");
        watcher.look();
        mounted = null;
        watcher.look();
        assertEquals(List.of("+/media/a"), events);
    }

    @Test
    @DisplayName("a card that takes the place of another between two looks is announced")
    void swapped() {
        mounted.add("/media/a");
        devices.add("/media/a");
        watcher.look();
        identity = "#2";
        watcher.look();
        assertEquals(List.of("+/media/a", "-", "+/media/a"), events);
    }

    @Test
    @DisplayName("a volume that does not answer does not hide the device after it, and is asked only once")
    void silentVolume() throws Exception {
        CountDownLatch never = new CountDownLatch(1);
        AtomicInteger asked = new AtomicInteger();
        PartitionWatcher patient = new PartitionWatcher(() -> List.of("/network", "/media/a"), path -> {
            if (path.equals("/network")) {
                asked.incrementAndGet();
                try {
                    never.await();
                } catch (InterruptedException e) {
                    return Optional.empty();
                }
            }
            return devices.contains(path) ? Optional.of(path) : Optional.empty();
        }, path -> events.add("+" + path), () -> events.add("-"), 200);
        patient.look();
        patient.look();
        assertEquals(1, asked.get());

        devices.add("/media/a");
        patient.look();

        assertEquals(List.of("+/media/a"), events);
        never.countDown();
    }

    @Test
    @DisplayName("a volume is a device when its metadata can be one's, not because of the names of its files")
    void identification(@TempDir Path volume) throws IOException {
        assertEquals(Optional.empty(), FsStoryTellerAsyncDriver.identifyDevice(volume.toString()));

        Files.write(volume.resolve(".pi"), new byte[0]);
        for (byte[] notMetadata : new byte[][]{{}, {7}, "notes".getBytes(), new byte[5000]}) {
            Files.write(volume.resolve(".md"), notMetadata);
            assertEquals(Optional.empty(), FsStoryTellerAsyncDriver.identifyDevice(volume.toString()));
        }

        Files.write(volume.resolve(".md"), new byte[]{7, 0, 1});
        Optional<String> first = FsStoryTellerAsyncDriver.identifyDevice(volume.toString());
        Files.write(volume.resolve(".md"), new byte[]{7, 0, 2});
        assertTrue(first.isPresent());
        assertNotEquals(first, FsStoryTellerAsyncDriver.identifyDevice(volume.toString()));
    }
}
