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
import studio.driver.event.TransferProgressListener;
import studio.driver.model.TransferStatus;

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
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What a transfer that fails leaves behind: nothing of its own, and everything that was not.
 *
 * <p><strong>Specifications.</strong> A failed upload used to leave its folder under {@code .content},
 * which then made every later upload of the same pack refuse. The rule is ownership: the folder is
 * created exclusively by the operation that fills it, so that operation may remove it, and nothing
 * else may be. {@code UploadDestinationOwnershipTest} holds the other half.
 */
class FailedTransferCleanupTest {

    private static final UUID PACK = UUID.fromString("66666666-7777-8888-9999-aaaaccccdddd");
    private static final UUID OTHER = UUID.fromString("11111111-2222-3333-4444-5555aaaabbbb");

    @TempDir
    Path partition;

    @TempDir
    Path library;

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

    private Path sourcePack() throws IOException {
        Path pack = Files.createDirectories(library.resolve("source-pack"));
        Files.write(pack.resolve(".cleartext"), new byte[0]);
        for (String name : Arrays.asList("ni", "ri", "si", "li")) {
            Files.write(pack.resolve(name), new byte[600]);
        }
        return pack;
    }

    private Path contentFolder(FsStoryTellerAsyncDriver driver) {
        return partition.resolve(".content").resolve(driver.computePackFolderName(PACK.toString()));
    }

    @Test
    @DisplayName("a copy that fails part-way leaves no folder, and the same pack can be sent again")
    void failedCopy() throws IOException {
        FsStoryTellerAsyncDriver driver = DriverTestSupport.pluggedDriverMountedOn(partition);
        // An unknown firmware is refused after the folder has been claimed: the shortest way there
        byte[] metadata = Files.readAllBytes(partition.resolve(".md"));
        byte[] unsupported = metadata.clone();
        unsupported[2] = '9';
        Files.write(partition.resolve(".md"), unsupported);

        assertThrows(CompletionException.class,
                () -> driver.uploadPack(PACK.toString(), sourcePack().toString(), null).join());

        assertFalse(Files.exists(contentFolder(driver)), "the folder of the failed transfer");
        assertEquals(Arrays.asList(OTHER), index());

        Files.write(partition.resolve(".md"), metadata);
        driver.uploadPack(PACK.toString(), sourcePack().toString(), null).join();
        assertEquals(Arrays.asList(OTHER, PACK), index());
    }

    @Test
    @DisabledOnOs(value = OS.WINDOWS, disabledReason = "creating a symbolic link needs a privilege there")
    @DisplayName("files already copied are removed with the folder")
    void failureAfterSomeFiles() throws IOException {
        FsStoryTellerAsyncDriver driver = DriverTestSupport.pluggedDriverMountedOn(partition);
        Path source = sourcePack();
        // Listed with the other files, and impossible to read
        Files.createSymbolicLink(source.resolve("zz"), library.resolve("missing"));

        assertThrows(Exception.class, () -> driver.uploadPack(PACK.toString(), source.toString(), null).join());

        assertFalse(Files.exists(contentFolder(driver)));
        assertEquals(Arrays.asList(OTHER), index());
    }

    @Test
    @DisplayName("an index that cannot be written takes the content back with it")
    void failedIndexWrite() throws IOException {
        FsStoryTellerAsyncDriver driver = DriverTestSupport.pluggedDriverMountedOn(partition,
                (path, uuids) -> {
                    throw new IOException("card full");
                });
        byte[] before = Files.readAllBytes(partition.resolve(".pi"));

        CompletionException failure = assertThrows(CompletionException.class,
                () -> driver.uploadPack(PACK.toString(), sourcePack().toString(), null).join());

        assertTrue(rootMessage(failure).contains("card full"), "the first cause is reported");
        assertFalse(Files.exists(contentFolder(driver)));
        assertArrayEquals(before, Files.readAllBytes(partition.resolve(".pi")));
    }

    @Test
    @DisplayName("a pack the index lists after all keeps its content")
    void failureReportedAfterTheIndexWasReplaced() throws IOException {
        PackIndexWriter real = new TemporaryFilePackIndexWriter();
        FsStoryTellerAsyncDriver driver = DriverTestSupport.pluggedDriverMountedOn(partition,
                (path, uuids) -> {
                    real.write(path, uuids);
                    throw new IOException("reported too late");
                });

        assertThrows(CompletionException.class,
                () -> driver.uploadPack(PACK.toString(), sourcePack().toString(), null).join());

        assertEquals(Arrays.asList(OTHER, PACK), index());
        assertTrue(Files.isRegularFile(contentFolder(driver).resolve("ni")));
    }

    @Test
    @DisplayName("a listener that throws once the pack is installed does not uninstall it")
    void listenerFailure() throws IOException {
        FsStoryTellerAsyncDriver driver = DriverTestSupport.pluggedDriverMountedOn(partition);

        assertThrows(CompletionException.class,
                () -> driver.uploadPack(PACK.toString(), sourcePack().toString(), new TransferProgressListener() {
                    @Override
                    public void onProgress(TransferStatus status) {
                    }

                    @Override
                    public void onComplete(TransferStatus status) {
                        throw new IllegalStateException("listener");
                    }
                }).join());

        assertEquals(Arrays.asList(OTHER, PACK), index());
        assertTrue(Files.isRegularFile(contentFolder(driver).resolve("ni")));
    }

    @Test
    @DisplayName("a pack listed in the index without its content gets it back, and no second entry")
    void contentRestored() throws IOException {
        writeIndex(PACK, OTHER);
        FsStoryTellerAsyncDriver driver = DriverTestSupport.pluggedDriverMountedOn(partition);

        driver.uploadPack(PACK.toString(), sourcePack().toString(), null).join();

        assertEquals(Arrays.asList(PACK, OTHER), index(), "same entries, same order");
        assertTrue(Files.isRegularFile(contentFolder(driver).resolve("ni")));
    }

    @Test
    @DisplayName("two uploads at once both end up in the index")
    void concurrentUploads() throws IOException {
        FsStoryTellerAsyncDriver driver = DriverTestSupport.pluggedDriverMountedOn(partition);
        String source = sourcePack().toString();
        List<UUID> uuids = new ArrayList<>();
        List<CompletableFuture<?>> uploads = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            UUID uuid = new UUID(7, 0xA0000000L + i);
            uuids.add(uuid);
            uploads.add(driver.uploadPack(uuid.toString(), source, null));
        }

        CompletableFuture.allOf(uploads.toArray(new CompletableFuture[0])).join();

        assertEquals(13, index().size());
        assertTrue(index().containsAll(uuids));
    }

    @Test
    @DisplayName("a download that fails leaves no half pack in the library")
    void failedDownload() throws IOException {
        writeIndex(PACK);
        FsStoryTellerAsyncDriver driver = DriverTestSupport.pluggedDriverMountedOn(partition);
        Path onDevice = Files.createDirectories(contentFolder(driver));
        Files.write(onDevice.resolve("ni"), new byte[600]);
        Files.write(onDevice.resolve("ri"), new byte[600]);
        byte[] metadata = Files.readAllBytes(partition.resolve(".md"));
        metadata[2] = '9';
        Files.write(partition.resolve(".md"), metadata);

        assertThrows(CompletionException.class,
                () -> driver.downloadPack(PACK.toString(), library.toString(), null).join());

        assertFalse(Files.exists(library.resolve(PACK.toString())));
        assertTrue(Files.isRegularFile(onDevice.resolve("ni")), "the device is not touched");
    }

    @Test
    @DisplayName("a library folder that was already there is neither filled nor removed")
    void downloadOntoAnExistingFolder() throws IOException {
        writeIndex(PACK);
        FsStoryTellerAsyncDriver driver = DriverTestSupport.pluggedDriverMountedOn(partition);
        Path onDevice = Files.createDirectories(contentFolder(driver));
        Files.write(onDevice.resolve("ni"), new byte[600]);
        Path mine = Files.createDirectories(library.resolve(PACK.toString()));
        Files.write(mine.resolve("note"), new byte[]{1});

        assertThrows(CompletionException.class,
                () -> driver.downloadPack(PACK.toString(), library.toString(), null).join());

        assertTrue(Files.exists(mine.resolve("note")));
        assertFalse(Files.exists(mine.resolve("ni")));
    }

    private static String rootMessage(Throwable failure) {
        Throwable cause = failure;
        while (cause.getCause() != null) {
            cause = cause.getCause();
        }
        return String.valueOf(cause.getMessage());
    }
}
