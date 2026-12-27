/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package studio.metadata;

import com.google.gson.JsonParser;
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
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The names of the official packs were downloaded once, by the first start, and never again: every pack
 * that came out later had no name. Nothing here reaches the network.
 */
@DisplayName("Refreshing the database of official packs")
class OfficialDatabaseRefreshTest {

    private static final String OLD = "aaaaaaaa-0000-0000-0000-000000000000";
    private static final String NEW = "bbbbbbbb-0000-0000-0000-000000000000";

    @TempDir
    Path home;

    private Path database;
    private String formerHome, formerDatabase, formerRefresh;
    /** What is left for later. A test runs it when it wants to. */
    private final List<Runnable> background = new ArrayList<>();
    private int downloads;

    @BeforeEach
    void setUp() throws IOException {
        formerHome = System.setProperty("user.home", home.toString());
        formerDatabase = System.clearProperty(DatabaseMetadataService.OFFICIAL_DB_PROP);
        formerRefresh = System.clearProperty(DatabaseMetadataService.REFRESH_PROP);
        database = Files.createDirectories(home.resolve(".studio/db")).resolve("official.json");
    }

    @AfterEach
    void tearDown() {
        System.setProperty("user.home", formerHome);
        restore(DatabaseMetadataService.OFFICIAL_DB_PROP, formerDatabase);
        restore(DatabaseMetadataService.REFRESH_PROP, formerRefresh);
    }

    private static void restore(String key, String value) {
        if (value == null) {
            System.clearProperty(key);
        } else {
            System.setProperty(key, value);
        }
    }

    private static String pack(String uuid, String title) {
        return "\"key of " + title + "\":{\"uuid\":\"" + uuid + "\",\"locales_available\":{\"fr_FR\":true},"
                + "\"localized_infos\":{\"fr_FR\":{\"title\":\"" + title + "\",\"description\":\"\","
                + "\"image\":{\"image_url\":\"/i.png\"}}}}";
    }

    private void given(int days, String... packs) throws IOException {
        Files.write(database, ("{" + String.join(",", packs) + "}").getBytes(StandardCharsets.UTF_8));
        Files.setLastModifiedTime(database, FileTime.from(Instant.now().minusSeconds(days * 86400L)));
    }

    private DatabaseMetadataService start(Callable<String> answer) {
        return new DatabaseMetadataService(false, () -> {
            downloads++;
            return JsonParser.parseString(answer.call()).getAsJsonObject();
        }, background::add);
    }

    private static String title(DatabaseMetadataService service, String uuid) {
        return service.getOfficialMetadata(uuid).map(DatabasePackMetadata::getTitle).orElse(null);
    }

    @Test
    @DisplayName("an old database is refreshed after the start, which does not wait")
    void refreshed() throws IOException {
        given(8, pack(OLD, "Former"));

        DatabaseMetadataService service = start(() -> "{" + pack(OLD, "Renamed") + "," + pack(NEW, "New") + "}");
        assertEquals("Former", title(service, OLD));
        assertEquals(0, downloads);
        background.forEach(Runnable::run);

        assertEquals("Renamed", title(service, OLD));
        assertEquals("New", title(service, NEW));
        // And at the next start, without asking again
        DatabaseMetadataService next = start(() -> "{}");
        assertEquals("Renamed", title(next, OLD));
        assertEquals("New", title(next, NEW));
        assertEquals(1, background.size());
    }

    @Test
    @DisplayName("a pack withdrawn from the store keeps its name")
    void withdrawn() throws IOException {
        given(8, pack(OLD, "Former"));

        DatabaseMetadataService service = start(() -> "{" + pack(NEW, "New") + "}");
        background.forEach(Runnable::run);

        assertEquals("Former", title(service, OLD));
        assertEquals("Former", title(start(() -> "{}"), OLD));
    }

    @Test
    @DisplayName("so does one the answer no longer describes")
    void undescribed() throws IOException {
        given(8, pack(OLD, "Former"));

        DatabaseMetadataService service = start(() -> "{\"x\":{\"uuid\":\"" + OLD + "\"}," + pack(NEW, "New") + "}");
        background.forEach(Runnable::run);

        assertEquals("Former", title(service, OLD));
        assertEquals("New", title(service, NEW));
        assertEquals("Former", title(start(() -> "{}"), OLD));
    }

    @Test
    @DisplayName("a failure, or an answer without a pack, leaves the database as it was")
    void failures() throws IOException {
        given(8, pack(OLD, "Former"));
        byte[] before = Files.readAllBytes(database);

        List<Callable<String>> answers = new ArrayList<>();
        answers.add(() -> { throw new IOException("offline"); });
        answers.add(() -> "{}");
        answers.add(() -> "{\"error\":\"no\"}");
        answers.add(() -> "<html>captive portal</html>");
        for (Callable<String> answer : answers) {
            background.clear();
            DatabaseMetadataService service = start(answer);
            background.forEach(Runnable::run);

            assertEquals("Former", title(service, OLD));
            assertArrayEquals(before, Files.readAllBytes(database));
        }
        assertEquals(answers.size(), downloads);
    }

    @Test
    @DisplayName("a recent database is left alone")
    void recent() throws IOException {
        given(6, pack(OLD, "Former"));
        start(() -> "{}");
        assertTrue(background.isEmpty());
    }

    @Test
    @DisplayName("so is any database, when refreshing is turned off")
    void turnedOff() throws IOException {
        given(400, pack(OLD, "Former"));
        System.setProperty(DatabaseMetadataService.REFRESH_PROP, "false");
        start(() -> "{}");
        assertTrue(background.isEmpty());
    }

    @Test
    @DisplayName("so is one that was given on the command line")
    void givenDatabase() throws IOException {
        given(400, pack(OLD, "Former"));
        System.setProperty(DatabaseMetadataService.OFFICIAL_DB_PROP, database.toString());
        assertEquals("Former", title(start(() -> "{}"), OLD));
        assertTrue(background.isEmpty());
    }

    @Test
    @DisplayName("without a database, the first start waits for it, as before")
    void firstStart() {
        DatabaseMetadataService service = start(() -> "{" + pack(NEW, "New") + "}");
        assertEquals("New", title(service, NEW));
        assertTrue(background.isEmpty());
        assertTrue(Files.isRegularFile(database));
        assertFalse(service.isOfficialPack(OLD));
    }
}
