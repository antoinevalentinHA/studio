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
        writer = new BackedUpPackIndexWriter(new TemporaryFilePackIndexWriter(), new PackIndexBackups(backups));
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
    @DisplayName("Reordering packs through the driver leaves the previous index and the new one on the computer")
    void throughTheDriver() throws Exception {
        byte[] before = Files.readAllBytes(index);

        DriverTestSupport.pluggedDriverMountedOn(partition, writer)
                .reorderPacks(Arrays.asList(SECOND.toString(), FIRST.toString())).get();

        assertFalse(Arrays.equals(before, Files.readAllBytes(index)));
        assertEquals(2, copies().size());
        assertArrayEquals(before, Files.readAllBytes(copies().get(0)));
        assertArrayEquals(Files.readAllBytes(index), Files.readAllBytes(copies().get(1)));
    }

    @Test
    @DisplayName("An index changed by another tool is copied before being replaced")
    void changedElsewhere() throws Exception {
        byte[] theirs = new byte[16];
        Arrays.fill(theirs, (byte) 9);
        Files.write(index, theirs);

        writer.write(index.toString(), Collections.singletonList(FIRST));

        assertEquals(3, copies().size());
        assertArrayEquals(theirs, Files.readAllBytes(copies().get(1)));
    }

    @Test
    @DisplayName("The same index is not copied twice in a row")
    void unchanged() throws Exception {
        writer.write(index.toString(), Arrays.asList(FIRST, SECOND));

        assertEquals(1, copies().size());
    }

    @Test
    @DisplayName("Two devices do not share their copies")
    void twoDevices() throws Exception {
        Files.write(partition.resolve(".md"), new byte[]{4, 5, 6});
        writer.write(index.toString(), Collections.singletonList(SECOND));

        assertEquals(2, copies().stream().map(Path::getParent).distinct().count());
    }

    private Path plant(String name, int content) throws IOException {
        Path device = copies().get(0).getParent();
        return Files.write(device.resolve(name), new byte[]{(byte) content});
    }

    @Test
    @DisplayName("Only the oldest copies go, never the last of a day, and nothing that is not a copy")
    void oldestRemoved() throws Exception {
        Path notes = plant("notes.txt", 1);
        Path aDay = plant("20191231-000000-000.pi", 1);
        List<Path> nextDay = new ArrayList<>();
        for (int i = 0; i < PackIndexBackups.KEPT; i++) {
            nextDay.add(plant(String.format("20200101-000000-%03d.pi", i), i));
        }

        writer.write(index.toString(), Collections.singletonList(SECOND));

        assertEquals(PackIndexBackups.KEPT + 1, copies().size());
        assertTrue(Files.exists(notes));
        assertTrue(Files.exists(aDay), "the only one of its day");
        assertFalse(Files.exists(nextDay.get(2)));
        assertTrue(Files.exists(nextDay.get(3)));
        assertArrayEquals(Files.readAllBytes(index), Files.readAllBytes(copies().get(PackIndexBackups.KEPT - 1)));
    }

    @Test
    @DisplayName("With the clock set back, the latest copy still comes last and stays")
    void clockSetBack() throws Exception {
        for (int i = 0; i < PackIndexBackups.KEPT; i++) {
            plant(String.format("29990101-000000-%03d.pi", i), i);
        }

        writer.write(index.toString(), Collections.singletonList(SECOND));

        List<Path> left = copies();
        assertArrayEquals(Files.readAllBytes(index), Files.readAllBytes(left.get(left.size() - 1)));
    }

    @Test
    @DisplayName("A copy that cannot be made does not prevent the write")
    void backupImpossible() throws Exception {
        Path taken = Files.write(folder.resolve("a-file"), new byte[]{1});

        new BackedUpPackIndexWriter(new TemporaryFilePackIndexWriter(), new PackIndexBackups(taken))
                .write(index.toString(), Collections.singletonList(FIRST));

        assertEquals(16, Files.size(index));
    }

    @Test
    @DisplayName("The copy exists when the write fails")
    void writeFails() throws Exception {
        Path elsewhere = folder.resolve("elsewhere");
        PackIndexWriter failing = new BackedUpPackIndexWriter((path, packs) -> {
            throw new IOException("card removed");
        }, new PackIndexBackups(elsewhere));

        assertThrows(IOException.class, () -> failing.write(index.toString(), Collections.singletonList(FIRST)));

        assertEquals(List.of(Arrays.asList(FIRST, SECOND)), new PackIndexBackups(elsewhere).usableLists(index));
    }

    @Test
    @DisplayName("What a damaged index left among the copies is not a list")
    void damagedCopies() throws Exception {
        plant("29990101-000000-000.pi", 1);
        Files.write(copies().get(0).resolveSibling("29990101-000000-001.pi"), new byte[32]);
        Files.write(copies().get(0).resolveSibling("29990101-000000-002.pi"), new byte[0]);

        assertEquals(List.of(Arrays.asList(FIRST, SECOND)), new PackIndexBackups(backups).usableLists(index));
    }
}
