/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package studio.driver.fs;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What a transfer may not do: call an incomplete pack a success, list content that has not been
 * written out, or act on a card other than the one it started on.
 *
 * <p><strong>Specifications</strong>, each written from a scenario found by review. They run on an
 * ordinary folder: what a FAT32 card does when power goes is not something they can show.
 */
class TransferIntegrityTest {

    private static final UUID PACK = UUID.fromString("66666666-7777-8888-9999-aaaaccccdddd");
    private static final UUID OTHER = UUID.fromString("11111111-2222-3333-4444-5555aaaabbbb");
    /** Same last eight digits as {@link #OTHER}, hence the same folder on the card. */
    private static final UUID SAME_FOLDER = UUID.fromString("22222222-2222-3333-4444-5555aaaabbbb");
    private static final List<String> PACK_FILES = List.of("ni", "li", "ri", "si");

    @TempDir
    Path tmp;

    private Path card;
    private Path library;

    @BeforeEach
    void setUp() throws IOException {
        card = device("card", "SN0123456789ABCDEF012345");
        library = Files.createDirectory(tmp.resolve("library"));
    }

    private Path device(String name, String serial) throws IOException {
        Path root = Files.createDirectory(tmp.resolve(name));
        ByteArrayOutputStream md = new ByteArrayOutputStream();
        md.write(new byte[]{7, 0, '3', '.', '3'});
        md.write(new byte[21]);
        md.write(serial.getBytes(StandardCharsets.US_ASCII));
        md.write(new byte[14]);
        md.write(new byte[32]);
        Files.write(root.resolve(".md"), md.toByteArray());
        writeIndex(root);
        return root;
    }

    private static void writeIndex(Path root, UUID... uuids) throws IOException {
        ByteBuffer buffer = ByteBuffer.allocate(uuids.length * 16);
        for (UUID uuid : uuids) {
            buffer.putLong(uuid.getMostSignificantBits()).putLong(uuid.getLeastSignificantBits());
        }
        Files.write(root.resolve(".pi"), buffer.array());
    }

    private static Path pack(Path folder) throws IOException {
        Files.createDirectories(folder);
        for (String name : PACK_FILES) {
            Files.write(folder.resolve(name), new byte[600]);
        }
        return folder;
    }

    private static Path content(Path root, UUID uuid) {
        String id = uuid.toString();
        return root.resolve(".content").resolve(id.substring(id.length() - 8).toUpperCase());
    }

    private static Set<String> names(Path folder) throws IOException {
        try (Stream<Path> files = Files.list(folder)) {
            return files.map(file -> file.getFileName().toString()).collect(Collectors.toCollection(TreeSet::new));
        }
    }

    /** Records what is flushed. Static: Objenesis leaves the fields of an instance empty. */
    static class RecordingDriver extends FsStoryTellerAsyncDriver {

        static final Set<String> FLUSHED = java.util.concurrent.ConcurrentHashMap.newKeySet();

        @Override
        void flushFile(Path file) throws IOException {
            super.flushFile(file);
            FLUSHED.add(file.getFileName().toString());
        }
    }

    @Test
    @DisplayName("every file of a pack is flushed before the index mentions it")
    void contentBeforeIndex() throws IOException {
        RecordingDriver.FLUSHED.clear();
        Set<String> flushedWhenIndexed = new TreeSet<>();
        FsStoryTellerAsyncDriver driver = DriverTestSupport.pluggedDriverMountedOn(RecordingDriver.class, card,
                (path, uuids) -> flushedWhenIndexed.addAll(RecordingDriver.FLUSHED));

        driver.uploadPack(PACK.toString(), pack(library.resolve("source")).toString(), null).join();

        assertEquals(names(content(card, PACK)), flushedWhenIndexed);
        assertTrue(flushedWhenIndexed.contains("bt"), "the boot file, generated last, is one of them");
    }

    @Test
    @DisplayName("an incomplete pack of the library is not sent")
    void incompleteUpload() throws IOException {
        for (String missing : PACK_FILES) {
            Path source = pack(library.resolve("without-" + missing));
            Files.delete(source.resolve(missing));
            FsStoryTellerAsyncDriver driver = DriverTestSupport.pluggedDriverMountedOn(card);

            CompletionException failure = assertThrows(CompletionException.class,
                    () -> driver.uploadPack(PACK.toString(), source.toString(), null).join());

            assertTrue(DriverTestSupport.rootCause(failure).getMessage().contains("'" + missing + "'"));
            assertFalse(Files.exists(content(card, PACK)));
            assertEquals(0, Files.size(card.resolve(".pi")));
        }
    }

    @Test
    @DisplayName("an incomplete pack of the device is not taken for a good copy")
    void incompleteDownload() throws IOException {
        writeIndex(card, PACK);
        Files.delete(pack(content(card, PACK)).resolve("si"));
        FsStoryTellerAsyncDriver driver = DriverTestSupport.pluggedDriverMountedOn(card);

        assertThrows(CompletionException.class,
                () -> driver.downloadPack(PACK.toString(), library.toString(), null).join());

        assertEquals(Set.of(), names(library));
    }

    @Test
    @DisplayName("a download gets its name only once it is complete, and replaces what an interrupted one left")
    void downloadIsNamedLast() throws IOException {
        writeIndex(card, PACK);
        pack(content(card, PACK));
        Path interrupted = library.resolve(FsStoryTellerAsyncDriver.DOWNLOAD_FOLDER_PREFIX + PACK).resolve(PACK.toString());
        Files.createDirectories(interrupted);
        Files.write(interrupted.resolve("stale"), new byte[]{1});
        FsStoryTellerAsyncDriver driver = DriverTestSupport.pluggedDriverMountedOn(card);

        driver.downloadPack(PACK.toString(), library.toString(), null).join();

        assertEquals(Set.of(PACK.toString()), names(library));
        assertEquals(new TreeSet<>(List.of(".cleartext", "bt", "li", "ni", "ri", "si")), names(library.resolve(PACK.toString())));
    }

    @Test
    @DisplayName("removing a pack keeps a folder that another entry of the index uses")
    void sharedFolder() throws IOException {
        writeIndex(card, SAME_FOLDER, OTHER);
        pack(content(card, OTHER));
        FsStoryTellerAsyncDriver driver = DriverTestSupport.pluggedDriverMountedOn(card);

        driver.deletePack(SAME_FOLDER.toString()).join();

        assertTrue(Files.exists(content(card, OTHER).resolve("ni")));
        driver.deletePack(OTHER.toString()).join();
        assertFalse(Files.exists(content(card, OTHER)), "nothing refers to it any more");
    }

    @Test
    @DisabledOnOs(value = OS.WINDOWS, disabledReason = "mkfifo is what holds the transfer at a known point")
    @DisplayName("a device put in the place of another during a transfer is not touched")
    void deviceReplaced() throws Exception {
        Path source = pack(library.resolve("source"));
        Path held = source.resolve("zz");
        assertEquals(0, new ProcessBuilder("mkfifo", held.toString()).start().waitFor());
        Path second = device("second", "SN9999999999ABCDEF999999");
        writeIndex(second, PACK);
        Path sameName = pack(content(second, PACK));
        byte[] its = "content of the second device".getBytes(StandardCharsets.US_ASCII);
        Set<String> itsFiles = new TreeSet<>(PACK_FILES);
        itsFiles.add("zz");
        for (String name : itsFiles) {
            Files.write(sameName.resolve(name), its);
        }
        FsStoryTellerAsyncDriver driver = DriverTestSupport.pluggedDriverMountedOn(card);

        CompletableFuture<?> upload = CompletableFuture.supplyAsync(
                () -> driver.uploadPack(PACK.toString(), source.toString(), null)).thenCompose(transfer -> transfer);
        // Opening a named pipe waits for the other end: from here on the transfer is reading this file
        try (java.io.OutputStream pipe = Files.newOutputStream(held)) {
            Files.move(card, tmp.resolve("unplugged"));
            Files.move(second, card);
            pipe.write(new byte[600]);
        }

        assertThrows(java.util.concurrent.ExecutionException.class, () -> upload.get(20, TimeUnit.SECONDS));
        assertEquals(itsFiles, names(content(card, PACK)));
        for (String name : itsFiles) {
            assertArrayEquals(its, Files.readAllBytes(content(card, PACK).resolve(name)), name);
        }
        assertEquals(16, Files.size(card.resolve(".pi")));
    }

    @Test
    @DisplayName("a second device plugged during a transfer does not get the index entry of the first")
    void secondDevicePlugged() throws Exception {
        Path source = pack(library.resolve("source"));
        Path second = device("second", "SN9999999999ABCDEF999999");
        FsStoryTellerAsyncDriver[] driver = new FsStoryTellerAsyncDriver[1];
        PackIndexWriter writer = new TemporaryFilePackIndexWriter();
        driver[0] = DriverTestSupport.pluggedDriverMountedOn(card, writer);
        CompletableFuture<?> upload = driver[0].uploadPack(PACK.toString(), source.toString(), new studio.driver.event.TransferProgressListener() {
            @Override
            public void onProgress(studio.driver.model.TransferStatus status) {
            }

            @Override
            public void onComplete(studio.driver.model.TransferStatus status) {
            }
        });
        // Whenever the change comes, the transfer belongs to the card it started on
        DriverTestSupport.setField(driver[0], "partitionMountPoint", second.toString());

        upload.get(20, TimeUnit.SECONDS);

        assertEquals(16, Files.size(card.resolve(".pi")));
        assertTrue(Files.exists(content(card, PACK).resolve("ni")));
        assertEquals(0, Files.size(second.resolve(".pi")));
    }

    @Test
    @DisplayName("unplugging another device leaves the one in use alone")
    void otherDeviceUnplugged() throws Exception {
        FsStoryTellerAsyncDriver driver = DriverTestSupport.pluggedDriverMountedOn(card);
        DriverTestSupport.setField(driver, "listeners", new java.util.ArrayList<>());

        driver.handleDeviceUnplugged(DriverTestSupport.newInertDevice(2));

        assertEquals(List.of(), driver.getPacksList().get());
        driver.handleDeviceUnplugged(DriverTestSupport.newInertDevice(1));
        assertThrows(java.util.concurrent.ExecutionException.class, () -> driver.getPacksList().get());
    }
}
