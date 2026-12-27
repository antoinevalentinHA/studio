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
import studio.driver.model.fs.PartitionCheck;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletionException;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Giving a device its list of packs back, after its index was damaged.
 *
 * <p><strong>Specifications.</strong> The list proposed only ever names packs that a former list of the
 * same device names and whose folder is on the card, whole as far as can be told without reading it.
 */
class IndexRestorationTest {

    private static final UUID A = UUID.fromString("11111111-2222-3333-4444-5555aaaaaaaa");
    private static final UUID B = UUID.fromString("11111111-2222-3333-4444-5555bbbbbbbb");
    private static final UUID C = UUID.fromString("11111111-2222-3333-4444-5555cccccccc");

    @TempDir
    Path folder;

    private Path card;
    private FsStoryTellerAsyncDriver driver;

    @BeforeEach
    void setUp() throws IOException {
        card = Files.createDirectory(folder.resolve("card"));
        Files.write(card.resolve(".md"), new byte[]{7, 0, '3', '.', '3', 1, 2, 3});
        driver = DriverTestSupport.pluggedDriverMountedOn(card, new BackedUpPackIndexWriter(
                new TemporaryFilePackIndexWriter(), new PackIndexBackups(DriverTestSupport.backupsOf(card))));
        for (UUID uuid : List.of(A, B, C)) {
            content(uuid);
        }
        Files.write(card.resolve(".pi"), index(C, B, A));
        // As ordinary use does: the list the device ends up with is copied
        driver.reorderPacks(Arrays.asList(A.toString(), B.toString(), C.toString())).join();
    }

    private Path content(UUID uuid) throws IOException {
        Path pack = Files.createDirectories(card.resolve(".content").resolve(driver.computePackFolderName(uuid.toString())));
        for (String name : List.of("ni", "li", "ri", "si", "bt")) {
            Files.write(pack.resolve(name), new byte[600]);
        }
        return pack;
    }

    private static byte[] index(UUID... uuids) {
        ByteBuffer buffer = ByteBuffer.allocate(16 * uuids.length);
        for (UUID uuid : uuids) {
            buffer.putLong(uuid.getMostSignificantBits()).putLong(uuid.getLeastSignificantBits());
        }
        return buffer.array();
    }

    private PartitionCheck check() {
        return driver.checkPartition().join();
    }

    @Test
    @DisplayName("an index emptied, blanked, cut or gone gets the last known list back, in its order")
    void restored() throws IOException {
        byte[][] damages = {new byte[0], new byte[48], new byte[20], null};
        for (int i = 0; i < damages.length; i++) {
            if (damages[i] == null) {
                Files.delete(card.resolve(".pi"));
            } else {
                Files.write(card.resolve(".pi"), damages[i]);
            }
            assertEquals(List.of(A, B, C), check().getRestorable());

            assertEquals(3, driver.restoreIndex(folder.resolve("recovered" + i)).join());

            assertArrayEquals(index(A, B, C), Files.readAllBytes(card.resolve(".pi")));
            assertNull(check().getIndexProblem());
            assertTrue(check().getLeftovers().isEmpty());
        }
    }

    @Test
    @DisplayName("a pack whose folder is gone, incomplete or never finished is not listed")
    void onlyWhatIsThere() throws IOException {
        Files.write(card.resolve(".pi"), new byte[0]);
        Files.delete(content(A).resolve("bt"));
        Files.write(content(B).resolve("ni"), new byte[0]);

        assertEquals(List.of(C), check().getRestorable());
        driver.restoreIndex(folder.resolve("recovered")).join();

        assertArrayEquals(index(C), Files.readAllBytes(card.resolve(".pi")));
    }

    @Test
    @DisplayName("the temporary index of an interrupted write is the latest list, and is kept on the computer")
    void fromTheTemporaryIndex() throws IOException {
        Files.write(card.resolve(".pi"), new byte[0]);
        Files.write(card.resolve(".pi.new"), index(B, A));

        driver.restoreIndex(folder.resolve("recovered")).join();

        assertArrayEquals(index(B, A), Files.readAllBytes(card.resolve(".pi")));
        assertFalse(Files.exists(card.resolve(".pi.new")));
        assertArrayEquals(index(B, A), Files.readAllBytes(folder.resolve("recovered").resolve(".pi.new")));
    }

    @Test
    @DisplayName("a damaged temporary index does not hide the copies of the computer")
    void damagedTemporaryIndex() throws IOException {
        Files.write(card.resolve(".pi"), new byte[0]);
        Files.write(card.resolve(".pi.new"), new byte[32]);

        driver.restoreIndex(folder.resolve("recovered")).join();

        assertArrayEquals(index(A, B, C), Files.readAllBytes(card.resolve(".pi")));
    }

    @Test
    @DisplayName("an index that is not damaged is never replaced")
    void healthyIndex() throws IOException {
        Files.write(card.resolve(".pi"), index(C));

        assertThrows(CompletionException.class, () -> driver.restoreIndex(folder.resolve("recovered")).join());

        assertArrayEquals(index(C), Files.readAllBytes(card.resolve(".pi")));
    }

    @Test
    @DisplayName("a temporary index cut between two packs does not hide the full copy it is the beginning of")
    void temporaryIndexCut() throws IOException {
        Files.write(card.resolve(".pi"), new byte[0]);
        Files.write(card.resolve(".pi.new"), index(A));

        assertEquals(List.of(A, B, C), check().getRestorable());
    }

    @Test
    @DisplayName("a list found only in the temporary index is proposed again after a restoration that failed")
    void failedRestoration() throws Exception {
        driver.reorderPacks(Arrays.asList(C.toString(), A.toString(), B.toString())).join();
        Files.write(card.resolve(".pi"), new byte[0]);
        Files.write(card.resolve(".pi.new"), index(B, A, C));
        Object writer = new BackedUpPackIndexWriter((path, packs) -> { throw new IOException("unplugged"); },
                new PackIndexBackups(DriverTestSupport.backupsOf(card)));
        DriverTestSupport.setDriverField(driver, "packIndexWriter", writer);

        assertThrows(CompletionException.class, () -> driver.restoreIndex(folder.resolve("recovered")).join());

        assertEquals(List.of(B, A, C), check().getRestorable());
    }

    @Test
    @DisplayName("a device keeps its lists when its firmware is updated, on each generation")
    void updatedFirmware() throws IOException {
        byte[] v3 = new byte[80];
        v3[0] = 7;
        System.arraycopy("3.1.2".getBytes(), 0, v3, 2, 5);
        java.util.Arrays.fill(v3, 26, 50, (byte) '4');
        byte[] v2 = new byte[512];
        v2[0] = 3;
        v2[6] = 2;
        v2[17] = 42;
        for (byte[] metadata : List.of(v3, v2)) {
            Files.write(card.resolve(".md"), metadata);
            Files.write(card.resolve(".pi"), index(C, B, A));
            driver.reorderPacks(Arrays.asList(A.toString(), B.toString(), C.toString())).join();
            metadata[metadata == v3 ? 4 : 8] = '3';
            Files.write(card.resolve(".md"), metadata);
            Files.write(card.resolve(".pi"), new byte[0]);

            assertEquals(List.of(A, B, C), check().getRestorable());

            // Another serial number: another device
            metadata[metadata == v3 ? 30 : 17]++;
            Files.write(card.resolve(".md"), metadata);
            assertTrue(check().getRestorable().isEmpty());
        }
    }

    @Test
    @DisplayName("the list of one device is not given to another")
    void anotherDevice() throws IOException {
        Files.write(card.resolve(".md"), new byte[]{7, 0, '3', '.', '3', 9, 9, 9});
        Files.write(card.resolve(".pi"), new byte[0]);

        assertTrue(check().getRestorable().isEmpty());
        assertThrows(CompletionException.class, () -> driver.restoreIndex(folder.resolve("recovered")).join());
        assertEquals(0, Files.size(card.resolve(".pi")));
    }

    @Test
    @DisplayName("both work for a device known by its partition only, without USB")
    void withoutUsb() throws Exception {
        DriverTestSupport.setDriverField(driver, "device", null);
        Files.write(card.resolve(".pi"), new byte[0]);

        assertEquals(3, driver.restoreIndex(folder.resolve("recovered")).join());
        Files.write(card.resolve(".pi"), index(B, C));
        driver.putBack(driver.computePackFolderName(A.toString())).join();

        assertArrayEquals(index(B, C, A), Files.readAllBytes(card.resolve(".pi")));
    }

    @Test
    @DisplayName("a pack another tool dropped from the list can be put back, after the others")
    void putBack() throws IOException {
        Files.write(card.resolve(".pi"), index(B, C));
        String name = driver.computePackFolderName(A.toString());
        assertEquals(A, check().getLeftovers().get(0).getUuid());

        driver.putBack(name).join();

        assertArrayEquals(index(B, C, A), Files.readAllBytes(card.resolve(".pi")));
        assertThrows(CompletionException.class, () -> driver.putBack(name).join(), "it is no leftover any more");
    }

    @Test
    @DisplayName("a folder no list knows, or that is not whole, cannot be put back")
    void notRecognised() throws IOException {
        UUID stranger = UUID.fromString("11111111-2222-3333-4444-5555dddddddd");
        content(stranger);
        Files.write(card.resolve(".pi"), index(B, C));
        Files.delete(content(A).resolve("bt"));

        for (UUID uuid : List.of(stranger, A)) {
            assertThrows(CompletionException.class,
                    () -> driver.putBack(driver.computePackFolderName(uuid.toString())).join());
        }
        assertEquals(2, check().getLeftovers().stream().filter(leftover -> leftover.getUuid() == null).count());
        assertArrayEquals(index(B, C), Files.readAllBytes(card.resolve(".pi")));
    }

    @Test
    @DisplayName("nothing is left on the computer by a restoration that needed no file from the card")
    void noEmptyFolder() throws IOException {
        Files.write(card.resolve(".pi"), new byte[0]);

        driver.restoreIndex(folder.resolve("recovered")).join();

        try (Stream<Path> files = Files.list(folder)) {
            assertFalse(files.anyMatch(file -> file.getFileName().toString().equals("recovered")));
        }
    }
}
