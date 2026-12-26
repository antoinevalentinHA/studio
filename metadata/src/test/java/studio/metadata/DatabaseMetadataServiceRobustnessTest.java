/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package studio.metadata;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What the metadata databases withstand: damaged files, another process, another encoding.
 *
 * <p><strong>Specifications.</strong> Offline: the official database is a file made here, valid
 * enough that nothing is fetched.
 */
class DatabaseMetadataServiceRobustnessTest {

    private static final String OFFICIAL = "aaaaaaaa-2222-3333-4444-555555555555";
    private static final String PACK_A = "11111111-2222-3333-4444-555555555555";
    private static final String PACK_B = "22222222-2222-3333-4444-555555555555";

    @TempDir
    Path root;

    private Path unofficial;
    private String previousOfficial;
    private String previousUnofficial;

    @BeforeEach
    void setUp() throws IOException {
        unofficial = root.resolve("unofficial.json");
        previousOfficial = System.getProperty(DatabaseMetadataService.OFFICIAL_DB_PROP);
        previousUnofficial = System.getProperty(DatabaseMetadataService.UNOFFICIAL_DB_PROP);
        System.setProperty(DatabaseMetadataService.OFFICIAL_DB_PROP, root.resolve("official.json").toString());
        System.setProperty(DatabaseMetadataService.UNOFFICIAL_DB_PROP, unofficial.toString());
        // An official pack without any localized information
        write(root.resolve("official.json"), "{\"x\":{\"uuid\":\"" + OFFICIAL + "\"}}");
    }

    @AfterEach
    void tearDown() {
        restore(DatabaseMetadataService.OFFICIAL_DB_PROP, previousOfficial);
        restore(DatabaseMetadataService.UNOFFICIAL_DB_PROP, previousUnofficial);
    }

    private static void restore(String key, String value) {
        if (value == null) {
            System.clearProperty(key);
        } else {
            System.setProperty(key, value);
        }
    }

    private static void write(Path path, String content) throws IOException {
        Files.write(path, content.getBytes(StandardCharsets.UTF_8));
    }

    private static DatabasePackMetadata pack(String uuid, String title) {
        return new DatabasePackMetadata(uuid, title, null, null, false);
    }

    @Test
    @DisplayName("a damaged unofficial database does not prevent starting, and is kept")
    void damagedDatabaseIsSetAside() throws IOException {
        write(unofficial, "{\"" + PACK_A + "\": {\"title\": \"cut he");

        DatabaseMetadataService service = new DatabaseMetadataService(false);

        assertFalse(service.getUnofficialMetadata(PACK_A).isPresent());
        service.refreshUnofficialMetadata(pack(PACK_A, "Rebuilt"));
        assertEquals("Rebuilt", service.getUnofficialMetadata(PACK_A).get().getTitle());
        try (Stream<Path> files = Files.list(root)) {
            List<Path> kept = files.filter(f -> f.getFileName().toString().contains(".unreadable-"))
                    .collect(Collectors.toList());
            assertEquals(1, kept.size());
            assertTrue(new String(Files.readAllBytes(kept.get(0)), StandardCharsets.UTF_8).contains("cut he"));
        }
    }

    @Test
    @DisplayName("an incomplete official entry is an unknown pack, not an exception")
    void incompleteOfficialEntry() {
        DatabaseMetadataService service = new DatabaseMetadataService(false);

        assertTrue(service.isOfficialPack(OFFICIAL));
        assertFalse(service.getPackMetadata(OFFICIAL).isPresent());
    }

    @Test
    @DisplayName("several packs are recorded at once, and nothing is written when nothing changed")
    void unchangedMetadataIsNotWrittenAgain() throws IOException {
        DatabaseMetadataService service = new DatabaseMetadataService(true);
        List<DatabasePackMetadata> packs = Arrays.asList(pack(PACK_A, "A"), pack(PACK_B, "B"));
        service.refreshUnofficialMetadata(packs);
        assertEquals("B", service.getUnofficialMetadata(PACK_B).get().getTitle());
        FileTime longAgo = FileTime.fromMillis(1_500_000_000_000L);
        Files.setLastModifiedTime(unofficial, longAgo);

        service.refreshUnofficialMetadata(packs);

        assertEquals(longAgo, Files.getLastModifiedTime(unofficial));
    }

    @Test
    @DisplayName("what another process writes is seen, and not overwritten")
    void otherProcessIsSeen() {
        // The agent does this from inside the official application
        DatabaseMetadataService studio = new DatabaseMetadataService(true);
        DatabaseMetadataService agent = new DatabaseMetadataService(true);
        studio.refreshUnofficialMetadata(pack(PACK_A, "A"));

        agent.refreshUnofficialMetadata(pack(PACK_B, "From the agent"));

        assertEquals("From the agent", studio.getUnofficialMetadata(PACK_B).get().getTitle());
        studio.refreshUnofficialMetadata(pack(PACK_A, "A, again"));
        assertEquals("From the agent", agent.getUnofficialMetadata(PACK_B).get().getTitle());
        assertEquals("A, again", agent.getUnofficialMetadata(PACK_A).get().getTitle());
    }

    @Test
    @DisplayName("accents survive whatever the encoding of the process that reads the file")
    void fileIsAscii() throws IOException {
        DatabaseMetadataService service = new DatabaseMetadataService(true);
        String title = "L\u2019\u00e9t\u00e9 \u00e0 No\u00ebl \ud83c\udf84";

        service.refreshUnofficialMetadata(pack(PACK_A, title));

        for (byte b : Files.readAllBytes(unofficial)) {
            assertTrue(b >= 0, "a byte outside ASCII");
        }
        assertEquals(title, new DatabaseMetadataService(true).getUnofficialMetadata(PACK_A).get().getTitle());
    }
}
