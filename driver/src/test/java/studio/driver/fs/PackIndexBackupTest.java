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
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Specification: the index of a device is copied to the computer before being replaced. */
class PackIndexBackupTest {

    private static final UUID FIRST = UUID.fromString("11111111-2222-3333-4444-555555555555");
    private static final UUID SECOND = UUID.fromString("66666666-7777-8888-9999-aaaaaaaaaaaa");

    @TempDir
    Path folder;

    private Path partition;
    private Path index;
    private Path backups;
    private PackIndexWriter writer;

    @BeforeEach
    void setUp() throws IOException {
        partition = Files.createDirectory(folder.resolve("card"));
        index = partition.resolve(".pi");
        backups = folder.resolve("backup");
        Files.write(partition.resolve(".md"), new byte[]{1, 2, 3});
        writer = new BackedUpPackIndexWriter(new TemporaryFilePackIndexWriter(), backups);
        writer.write(index.toString(), Arrays.asList(FIRST, SECOND));
    }

    private List<Path> copies() throws IOException {
        if (!Files.exists(backups)) {
            return new ArrayList<>();
        }
        try (Stream<Path> files = Files.walk(backups)) {
            return files.filter(Files::isRegularFile).sorted().collect(Collectors.toList());
        }
    }

    @Test
    @DisplayName("Reordering packs through the driver leaves the previous index on the computer")
    void throughTheDriver() throws Exception {
        byte[] before = Files.readAllBytes(index);

        DriverTestSupport.pluggedDriverMountedOn(partition, writer)
                .reorderPacks(Arrays.asList(SECOND.toString(), FIRST.toString())).get();

        assertFalse(Arrays.equals(before, Files.readAllBytes(index)));
        assertEquals(1, copies().size());
        assertArrayEquals(before, Files.readAllBytes(copies().get(0)));
    }

    @Test
    @DisplayName("The same index is not copied twice in a row")
    void unchanged() throws Exception {
        writer.write(index.toString(), Arrays.asList(FIRST, SECOND));
        writer.write(index.toString(), Collections.singletonList(FIRST));

        assertEquals(1, copies().size());
    }

    @Test
    @DisplayName("Two devices do not share their copies")
    void twoDevices() throws Exception {
        writer.write(index.toString(), Collections.singletonList(FIRST));
        Files.write(partition.resolve(".md"), new byte[]{4, 5, 6});
        writer.write(index.toString(), Collections.singletonList(SECOND));

        assertEquals(2, copies().stream().map(Path::getParent).distinct().count());
    }

    @Test
    @DisplayName("Only the oldest copies go, and nothing that is not a copy")
    void oldestRemoved() throws Exception {
        writer.write(index.toString(), Collections.singletonList(FIRST));
        Path device = copies().get(0).getParent();
        Files.write(device.resolve("notes.txt"), new byte[]{1});
        for (int i = 0; i < BackedUpPackIndexWriter.KEPT; i++) {
            Files.write(device.resolve(String.format("20200101-000000-%03d.pi", i)), new byte[]{(byte) i});
        }
        byte[] current = Files.readAllBytes(index);

        writer.write(index.toString(), Collections.singletonList(SECOND));

        List<Path> left = copies();
        assertEquals(BackedUpPackIndexWriter.KEPT + 1, left.size());
        assertTrue(Files.exists(device.resolve("notes.txt")));
        assertFalse(Files.exists(device.resolve("20200101-000000-001.pi")));
        assertTrue(Files.exists(device.resolve("20200101-000000-002.pi")));
        assertArrayEquals(current, Files.readAllBytes(left.get(left.size() - 2)));
    }

    @Test
    @DisplayName("A copy that cannot be made does not prevent the write")
    void backupImpossible() throws Exception {
        Files.write(backups, new byte[]{1});

        writer.write(index.toString(), Collections.singletonList(FIRST));

        assertEquals(16, Files.size(index));
    }

    @Test
    @DisplayName("The copy exists when the write fails")
    void writeFails() throws Exception {
        PackIndexWriter failing = new BackedUpPackIndexWriter((path, packs) -> {
            throw new IOException("card removed");
        }, backups);

        assertThrows(IOException.class, () -> failing.write(index.toString(), Collections.singletonList(FIRST)));

        assertEquals(1, copies().size());
    }
}
