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
import studio.driver.StoryTellerException;
import studio.driver.model.fs.PartitionCheck;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletionException;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Specifications: finding what the index of a device does not account for, and taking it off the card
 * without losing it.
 */
class PartitionCheckTest {

    private static final UUID PACK = UUID.fromString("66666666-7777-8888-9999-aaaaccccdddd");
    private static final UUID OTHER = UUID.fromString("11111111-2222-3333-4444-5555aaaabbbb");

    @TempDir
    Path partition;

    @TempDir
    Path computer;

    private FsStoryTellerAsyncDriver driver;

    @BeforeEach
    void prepareDevice() throws IOException {
        // Device metadata, format version 7
        ByteArrayOutputStream md = new ByteArrayOutputStream();
        md.write(new byte[]{7, 0, '3', '.', '3'});
        md.write(new byte[21]);
        md.write("SN0123456789ABCDEF012345".getBytes(StandardCharsets.US_ASCII));
        md.write(new byte[14]);
        md.write(new byte[32]);
        Files.write(partition.resolve(".md"), md.toByteArray());
        writeIndex(OTHER);
        driver = DriverTestSupport.pluggedDriverMountedOn(partition);
        content(OTHER);
    }

    private void writeIndex(UUID... uuids) throws IOException {
        ByteBuffer buffer = ByteBuffer.allocate(uuids.length * 16);
        for (UUID uuid : uuids) {
            buffer.putLong(uuid.getMostSignificantBits()).putLong(uuid.getLeastSignificantBits());
        }
        Files.write(partition.resolve(".pi"), buffer.array());
    }

    private List<UUID> index() throws IOException {
        ByteBuffer buffer = ByteBuffer.wrap(Files.readAllBytes(partition.resolve(".pi")));
        List<UUID> uuids = new ArrayList<>();
        while (buffer.hasRemaining()) {
            uuids.add(new UUID(buffer.getLong(), buffer.getLong()));
        }
        return uuids;
    }

    private Path content(UUID uuid) throws IOException {
        Path folder = partition.resolve(".content").resolve(driver.computePackFolderName(uuid.toString()));
        Files.createDirectories(folder.resolve("rf").resolve("000"));
        for (String name : Arrays.asList("ni", "li", "ri", "si")) {
            Files.write(folder.resolve(name), new byte[600]);
        }
        Files.write(folder.resolve("rf").resolve("000").resolve("AAAAAAAA"), new byte[]{1, 2, 3});
        return folder;
    }

    private Path sourcePack() throws IOException {
        Path pack = Files.createDirectories(computer.resolve("source-pack"));
        Files.write(pack.resolve(".cleartext"), new byte[0]);
        for (String name : Arrays.asList("ni", "ri", "si", "li")) {
            Files.write(pack.resolve(name), new byte[600]);
        }
        return pack;
    }

    private List<String> leftovers() {
        return driver.checkPartition().join().getLeftovers().stream()
                .map(PartitionCheck.Leftover::getName).collect(Collectors.toList());
    }

    @Test
    @DisplayName("a healthy device has nothing to report")
    void healthy() {
        PartitionCheck check = driver.checkPartition().join();
        assertTrue(check.getLeftovers().isEmpty());
        assertTrue(check.getMissingContent().isEmpty());
    }

    @Test
    @DisplayName("leftover folder, leftover index and missing content are all reported")
    void everythingWrong() throws IOException {
        Path orphan = content(PACK);
        Files.write(partition.resolve(".pi.new"), new byte[32]);
        UUID gone = UUID.fromString("bbbbbbbb-cccc-dddd-eeee-ffff11112222");
        writeIndex(OTHER, gone);

        PartitionCheck check = driver.checkPartition().join();

        assertEquals(Arrays.asList(orphan.getFileName().toString(), ".pi.new"), leftovers());
        assertEquals(2403, check.getLeftovers().get(0).getSizeInBytes());
        assertFalse(check.getLeftovers().get(0).isIndex());
        assertTrue(check.getLeftovers().get(1).isIndex());
        assertEquals(List.of(gone), check.getMissingContent());
    }

    @Test
    @DisplayName("a folder set aside is on the computer, whole, and the pack can be sent again")
    void folderSetAside() throws IOException {
        Path orphan = content(PACK);
        String name = orphan.getFileName().toString();
        assertThrows(CompletionException.class,
                () -> driver.uploadPack(PACK.toString(), sourcePack().toString(), null).join());

        driver.setAside(name, computer.resolve("recovered").resolve("1")).join();

        assertFalse(Files.exists(orphan));
        Path copy = computer.resolve("recovered").resolve("1").resolve(name);
        assertArrayEquals(new byte[600], Files.readAllBytes(copy.resolve("ni")));
        assertArrayEquals(new byte[]{1, 2, 3},
                Files.readAllBytes(copy.resolve("rf").resolve("000").resolve("AAAAAAAA")));
        assertTrue(leftovers().isEmpty());

        driver.uploadPack(PACK.toString(), sourcePack().toString(), null).join();
        assertEquals(Arrays.asList(OTHER, PACK), index());
    }

    @Test
    @DisplayName("a temporary index set aside no longer prevents every change to the index")
    void indexSetAside() throws IOException {
        Files.write(partition.resolve(".pi.new"), new byte[]{9, 9});
        assertThrows(CompletionException.class, () -> driver.deletePack(OTHER.toString()).join());
        assertEquals(List.of(OTHER), index());

        driver.setAside(".pi.new", computer.resolve("1")).join();

        assertArrayEquals(new byte[]{9, 9}, Files.readAllBytes(computer.resolve("1").resolve(".pi.new")));
        driver.deletePack(OTHER.toString()).join();
        assertTrue(index().isEmpty());
    }

    @Test
    @DisplayName("a pack of the index, a path or an unknown name is never taken off the card")
    void onlyLeftovers() throws IOException {
        Path inUse = content(OTHER);
        for (String name : Arrays.asList(inUse.getFileName().toString(), "../.md", ".md", ".pi", "", ".", "..", "00000000")) {
            assertThrows(CompletionException.class,
                    () -> driver.setAside(name, computer.resolve("refused")).join(), name);
        }
        assertTrue(Files.exists(inUse.resolve("ni")));
        assertTrue(Files.exists(partition.resolve(".md")));
        assertFalse(Files.exists(computer.resolve("refused")));
    }

    @Test
    @DisplayName("a copy that cannot be made leaves the card as it was, and what was there on the computer too")
    void failedCopy() throws IOException {
        Path orphan = content(PACK);
        Path taken = Files.createDirectories(computer.resolve("taken"));
        Files.write(taken.resolve("mine"), new byte[]{1});

        assertThrows(CompletionException.class,
                () -> driver.setAside(orphan.getFileName().toString(), taken).join());

        assertTrue(Files.exists(orphan.resolve("ni")));
        assertTrue(Files.exists(taken.resolve("mine")));
    }

    @Test
    @DisplayName("the folder of a transfer in progress is not a leftover")
    void transferInProgress() throws IOException {
        // The index is written last: at that moment the folder is complete, and still not referenced
        List<List<String>> seen = new ArrayList<>();
        PackIndexWriter real = new TemporaryFilePackIndexWriter();
        FsStoryTellerAsyncDriver[] uploading = new FsStoryTellerAsyncDriver[1];
        uploading[0] = DriverTestSupport.pluggedDriverMountedOn(partition, (path, uuids) -> {
            String name = driver.computePackFolderName(PACK.toString());
            assertEquals(List.of(name), uploading[0].getUnreferencedPackContentFolders().join());
            seen.add(uploading[0].checkPartitionNow().getLeftovers().stream()
                    .map(PartitionCheck.Leftover::getName).collect(Collectors.toList()));
            assertThrows(StoryTellerException.class,
                    () -> uploading[0].setAsideNow(name, computer.resolve("stolen")));
            real.write(path, uuids);
        });

        uploading[0].uploadPack(PACK.toString(), sourcePack().toString(), null).join();

        assertEquals(List.of(List.of()), seen);
        assertEquals(Arrays.asList(OTHER, PACK), index());
        assertTrue(leftovers().isEmpty());
    }

    @Test
    @DisplayName("an entry without content can be removed from the index")
    void missingEntryRemoved() throws IOException {
        writeIndex(PACK, OTHER);
        assertEquals(List.of(PACK), driver.checkPartition().join().getMissingContent());

        driver.deletePack(PACK.toString()).join();

        assertEquals(List.of(OTHER), index());
    }

    @Test
    @DisplayName("an index emptied, blanked, cut or gone does not turn every pack into a leftover")
    void untrustworthyIndex() throws IOException {
        String name = driver.computePackFolderName(OTHER.toString());
        Files.write(partition.resolve(".pi.new"), new byte[32]);
        byte[][] indexes = {new byte[0], new byte[32], new byte[20], null};
        PartitionCheck.IndexProblem[] problems = {PartitionCheck.IndexProblem.EMPTY, PartitionCheck.IndexProblem.DAMAGED,
                PartitionCheck.IndexProblem.DAMAGED, PartitionCheck.IndexProblem.UNREADABLE};
        for (int i = 0; i < indexes.length; i++) {
            if (indexes[i] == null) {
                Files.delete(partition.resolve(".pi"));
            } else {
                Files.write(partition.resolve(".pi"), indexes[i]);
            }

            PartitionCheck check = driver.checkPartition().join();

            assertEquals(problems[i], check.getIndexProblem());
            assertEquals(List.of(), leftovers());
            for (String target : Arrays.asList(name, ".pi.new")) {
                assertThrows(CompletionException.class, () -> driver.setAside(target, computer.resolve("no")).join());
            }
            assertTrue(Files.exists(partition.resolve(".content").resolve(name).resolve("ni")));
            assertTrue(Files.exists(partition.resolve(".pi.new")), "it may be the only list left");
        }
    }

    @Test
    @DisplayName("a device without any pack has an empty index, and that is not a problem")
    void newDevice() throws IOException {
        writeIndex();
        driver.setAside("none", computer.resolve("no")).exceptionally(e -> null).join();
        org.apache.commons.io.FileUtils.deleteDirectory(partition.resolve(".content").toFile());

        assertNull(driver.checkPartition().join().getIndexProblem());
        driver.uploadPack(PACK.toString(), sourcePack().toString(), null).join();
        assertEquals(List.of(PACK), index());
    }

    @Test
    @DisplayName("nothing is copied to a device whose index cannot be completed afterwards")
    void uploadRefusedBeforeTheCopy() throws IOException {
        Files.write(partition.resolve(".pi"), new byte[20]);

        assertThrows(CompletionException.class,
                () -> driver.uploadPack(PACK.toString(), sourcePack().toString(), null).join());

        assertFalse(Files.exists(partition.resolve(".content").resolve(driver.computePackFolderName(PACK.toString()))));
        assertEquals(20, Files.size(partition.resolve(".pi")));
    }

    @Test
    @DisplayName("a pack cut short is named, does not hide the others, and can be sent again")
    void incompletePack() throws IOException {
        for (String damaged : Arrays.asList("ni", "si")) {
            writeIndex(PACK, OTHER);
            Path folder = content(PACK);
            if (damaged.equals("ni")) {
                Files.write(folder.resolve("ni"), new byte[0]);
            } else {
                Files.delete(folder.resolve(damaged));
            }

            assertTrue(driver.getPacksList().join().stream().anyMatch(pack -> pack.getUuid().equals(OTHER)));
            PartitionCheck check = driver.checkPartition().join();
            assertEquals(1, check.getIncomplete().size());
            assertEquals(PACK, check.getIncomplete().get(0).getUuid());
            assertEquals(List.of(), leftovers());

            driver.setAside(check.getIncomplete().get(0).getFolderName(), computer.resolve(damaged)).join();
            driver.uploadPack(PACK.toString(), sourcePack().toString(), null).join();

            assertEquals(Arrays.asList(PACK, OTHER), index(), "same place in the list");
            assertTrue(driver.checkPartition().join().getIncomplete().isEmpty());
            org.apache.commons.io.FileUtils.deleteDirectory(folder.toFile());
        }
    }

    @Test
    @DisplayName("the packs another tool hides from the device are not leftovers")
    void hiddenPacks() throws IOException {
        content(PACK);
        ByteBuffer hidden = ByteBuffer.allocate(16);
        hidden.putLong(PACK.getMostSignificantBits()).putLong(PACK.getLeastSignificantBits());
        Files.write(partition.resolve(".pi.hidden"), hidden.array());

        assertEquals(List.of(), leftovers());
    }

    @Test
    @DisplayName("sending a pack that is being sent says so")
    void sentTwice() throws IOException {
        List<String> reasons = new ArrayList<>();
        FsStoryTellerAsyncDriver[] uploading = new FsStoryTellerAsyncDriver[1];
        String source = sourcePack().toString();
        uploading[0] = DriverTestSupport.pluggedDriverMountedOn(partition, (path, uuids) ->
                reasons.add(assertThrows(CompletionException.class,
                        () -> uploading[0].uploadPack(PACK.toString(), source, null).join()).getCause().getMessage()));

        uploading[0].uploadPack(PACK.toString(), source, null).join();

        assertEquals(1, reasons.size());
        assertTrue(reasons.get(0).contains("already being transferred"), reasons.get(0));
    }
}
