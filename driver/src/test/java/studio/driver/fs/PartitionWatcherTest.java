/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package studio.driver.fs;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Specifications: detecting a device by its partition, for the machines where libusb is not available. */
class PartitionWatcherTest {

    private final List<String> events = new ArrayList<>();
    private final Set<String> devices = new HashSet<>();
    private List<String> mounted;
    private PartitionWatcher watcher;

    @BeforeEach
    void build() {
        mounted = new ArrayList<>(List.of("/", "/home"));
        watcher = new PartitionWatcher(() -> {
            if (mounted == null) {
                throw new IllegalStateException("cannot list volumes");
            }
            return mounted;
        }, devices::contains, path -> events.add("+" + path), () -> events.add("-"));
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
}
