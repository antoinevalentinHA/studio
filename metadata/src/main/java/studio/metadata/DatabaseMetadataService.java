/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package studio.metadata;

import com.google.gson.*;
import com.google.gson.stream.JsonReader;

import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.Callable;
import java.util.concurrent.Executor;
import java.util.logging.Level;
import java.util.logging.Logger;

public class DatabaseMetadataService {

    private static final Logger LOGGER = Logger.getLogger(DatabaseMetadataService.class.getName());

    public static final String OFFICIAL_DB_PROP = "studio.db.official";
    public static final String OFFICIAL_DB_JSON_PATH = "/.studio/db/official.json";
    public static final String THUMBNAILS_STORAGE_ROOT = "https://storage.googleapis.com/lunii-data-prod";
    public static final String LUNII_GUEST_TOKEN_URL = "https://server-auth-prod.lunii.com/guest/create";
    public static final String LUNII_PACKS_DATABASE_URL = "https://server-data-prod.lunii.com/v2/packs";
    public static final String UNOFFICIAL_DB_PROP = "studio.db.unofficial";
    public static final String UNOFFICIAL_DB_JSON_PATH = "/.studio/db/unofficial.json";

    /** `false` to only download the official database when there is none. */
    public static final String REFRESH_PROP = "studio.db.refresh";
    /** Packs come out a few times a month, and the database is several megabytes of someone else's server. */
    static final Duration OFFICIAL_DB_AGE = Duration.ofDays(7);

    /** Replaced as a whole: it is read while a refresh is under way. */
    private volatile Map<String, JsonObject> cachedOfficialDatabase = Collections.emptyMap();
    private final Callable<JsonObject> download;

    private JsonObject cachedUnofficialDatabase;
    private String cachedUnofficialStamp;

    public DatabaseMetadataService(boolean isAgent) {
        this(isAgent, DatabaseMetadataService::downloadOfficialDatabase, task -> {
            Thread thread = new Thread(task, "official-database-refresh");
            // Closing STUdio does not wait for it. The database in place is untouched until the last step.
            thread.setDaemon(true);
            thread.start();
        });
    }

    DatabaseMetadataService(boolean isAgent, Callable<JsonObject> download, Executor background) {
        this.download = download;
        // Read and cache official database
        if (!isAgent) {
            try {
                LOGGER.fine("Reading and caching official metadata database");
                // Read official metadata database file (path may be overridden by system property `studio.db.official`)
                String databasePath = System.getProperty(OFFICIAL_DB_PROP, System.getProperty("user.home") + OFFICIAL_DB_JSON_PATH);
                JsonObject officialRoot;
                officialRoot = readDatabaseFile(databasePath);   // throws IllegalStateException
                // Support newer file format which has an additional wrapper: { "code": "0.0", "response": { ...
                final JsonObject packsRoot = (officialRoot.keySet().contains("response")) ? officialRoot.getAsJsonObject("response") : officialRoot;
                if (packsRoot == null) {
                    throw new IllegalStateException("Failed to get json root node");
                }
                cachedOfficialDatabase = byUuid(packsRoot);
                if (isRefreshNeeded(databasePath)) {
                    // Not now: the server may be slow, or out of reach, and what is there is good enough to start
                    background.execute(() -> this.fetchOfficialDatabase(packsRoot));
                }
            } catch (FileNotFoundException e) {
                LOGGER.log(Level.WARNING, "Missing official metadata database file", e);
                this.fetchOfficialDatabase(new JsonObject());
            } catch (IOException e) {
                // Only reachable since the reader is closed: the read did not complete, so the
                // cache was not populated, and the same fallback applies as for a missing file.
                LOGGER.log(Level.WARNING, "Failed to read official metadata database file", e);
                this.fetchOfficialDatabase(new JsonObject());
            } catch (RuntimeException e) {
                // Graceful failure on invalid file content, whatever it holds in place of what is expected
                LOGGER.log(Level.WARNING, "Official metadata database file is invalid", e);
                this.fetchOfficialDatabase(new JsonObject());
            }
        }
        // Initialize empty unofficial database if needed
        String databasePath = unofficialDatabasePath();
        File unofficialDatabase = new File(databasePath);
        if (!isAgent && unofficialDatabase.isFile()) {
            this.setAsideIfUnreadable(unofficialDatabase);
        }
        if (!unofficialDatabase.isFile()) {
            try {
                writeDatabaseFile(databasePath, new JsonObject());
            } catch (IOException e) {
                LOGGER.log(Level.SEVERE, "Failed to initialize unofficial metadata database", e);
                throw new IllegalStateException("Failed to initialize unofficial metadata database");
            }
        } else if (!isAgent) {
            // Otherwise clear unofficial database from official packs metadata
            this.cleanUnofficialDatabase();
        }
    }

    /**
     * Renames an unofficial database that cannot be parsed, so that an empty one takes its place.
     *
     * <p>It used to stop the application from starting at all. What it holds is mostly rebuilt from
     * the library at the next listing, but not entirely, which is why it is kept and not deleted.
     */
    private void setAsideIfUnreadable(File database) {
        try {
            readDatabaseFile(database.getPath());
        } catch (JsonParseException | IllegalStateException e) {
            File aside = new File(database.getPath() + ".unreadable-" + System.currentTimeMillis());
            LOGGER.log(Level.SEVERE, "Unofficial metadata database file is invalid. Keeping it as " + aside, e);
            if (!database.renameTo(aside)) {
                throw new IllegalStateException("Invalid unofficial metadata database file: " + database, e);
            }
        } catch (IOException e) {
            LOGGER.log(Level.SEVERE, "Failed to read unofficial metadata database file", e);
        }
    }

    private static String unofficialDatabasePath() {
        // Path may be overridden by system property `studio.db.unofficial`
        return System.getProperty(UNOFFICIAL_DB_PROP, System.getProperty("user.home") + UNOFFICIAL_DB_JSON_PATH);
    }

    public Optional<DatabasePackMetadata> getPackMetadata(String uuid) {
        LOGGER.fine("Fetching metadata for pack: " + uuid);
        Optional<DatabasePackMetadata> metadata = this.getOfficialMetadata(uuid);
        if (!metadata.isPresent()) {
            metadata = this.getUnofficialMetadata(uuid);
        }
        return metadata;
    }

    public Optional<DatabasePackMetadata> getOfficialMetadata(String uuid) {
        LOGGER.fine("Fetching metadata from official database for pack: " + uuid);
        return Optional.ofNullable(cachedOfficialDatabase.get(uuid)).flatMap(packMetadata -> describe(uuid, packMetadata));
    }

    private static Optional<DatabasePackMetadata> describe(String uuid, JsonObject packMetadata) {
        try {
            // FIXME Handle multiple locales
            JsonObject localesAvailable = packMetadata.getAsJsonObject("locales_available");
            String locale = localesAvailable.keySet().contains("fr_FR") ? "fr_FR" : localesAvailable.keySet().stream().findFirst().get();
            JsonObject localizedInfos = packMetadata.getAsJsonObject("localized_infos").getAsJsonObject(locale);
            return Optional.of(new DatabasePackMetadata(
                    uuid,
                    localizedInfos.get("title").getAsString(),
                    localizedInfos.get("description").getAsString(),
                    THUMBNAILS_STORAGE_ROOT + localizedInfos.getAsJsonObject("image").get("image_url").getAsString(),
                    true
            ));
        } catch (RuntimeException e) {
            // The content is not ours. One incomplete entry must not hide every other pack.
            LOGGER.log(Level.WARNING, "Incomplete official metadata for pack: " + uuid, e);
            return Optional.empty();
        }
    }

    public boolean isOfficialPack(String uuid) {
        LOGGER.fine("Looking in official database for pack: " + uuid);
        return cachedOfficialDatabase.containsKey(uuid);
    }

    public synchronized Optional<DatabasePackMetadata> getUnofficialMetadata(String uuid) {
        LOGGER.fine("Fetching metadata from unofficial database for pack: " + uuid);
        // Fetch from unofficial metadata database file (path may be overridden by system property `studio.db.unofficial`)
        try {
            JsonObject unofficialRoot = readUnofficialDatabase();
            if (unofficialRoot.has(uuid)) {
                JsonObject packMetadata = unofficialRoot.getAsJsonObject(uuid);
                return Optional.of(new DatabasePackMetadata(
                        uuid,
                        Optional.ofNullable(packMetadata.get("title")).map(JsonElement::getAsString).orElse(null),
                        Optional.ofNullable(packMetadata.get("description")).map(JsonElement::getAsString).orElse(null),
                        Optional.ofNullable(packMetadata.get("image")).map(JsonElement::getAsString).orElse(null),
                        false
                ));
            }
        } catch (FileNotFoundException e) {
            LOGGER.log(Level.SEVERE, "Missing unofficial metadata database file", e);
        } catch (IOException e) {
            // Only reachable since the reader is closed: the read did not complete, so there is no
            // metadata to return, exactly as when the file is missing.
            LOGGER.log(Level.SEVERE, "Failed to read unofficial metadata database file", e);
        } catch (JsonParseException | IllegalStateException | ClassCastException | UnsupportedOperationException e) {
            LOGGER.log(Level.SEVERE, "Unofficial metadata database file is invalid", e);
        }

        // Missing metadata
        return Optional.empty();
    }

    private static Map<String, JsonObject> byUuid(JsonObject packs) {
        Map<String, JsonObject> byUuid = new HashMap<>();
        packs.keySet().forEach(key -> {
            // One entry that is not what is expected must not cost all the others
            try {
                JsonObject packMetadata = packs.getAsJsonObject(key);
                byUuid.put(packMetadata.get("uuid").getAsString(), packMetadata);
            } catch (RuntimeException e) {
                LOGGER.log(Level.WARNING, "Ignoring an unexpected entry of the official metadata database: " + key, e);
            }
        });
        return byUuid;
    }

    /** A database given with `studio.db.official` belongs to whoever gave it: it is never refreshed. */
    private static boolean isRefreshNeeded(String databasePath) {
        return System.getProperty(OFFICIAL_DB_PROP) == null
                && Boolean.parseBoolean(System.getProperty(REFRESH_PROP, "true"))
                && new File(databasePath).lastModified() < System.currentTimeMillis() - OFFICIAL_DB_AGE.toMillis();
    }

    /**
     * Downloads the database, and puts it in place of the former one. Whatever goes wrong, the former one
     * stays, on the disk and in memory.
     *
     * <p>Packs that are no longer in the answer are kept: a pack withdrawn from the store is still on the
     * devices and in the libraries of those who have it, and would lose its name.
     */
    private void fetchOfficialDatabase(JsonObject former) {
        try {
            LOGGER.fine("Fetching official metadata database");
            JsonObject packs = download.call();
            Map<String, JsonObject> known = byUuid(packs);
            if (known.isEmpty()) {
                throw new IllegalStateException("The answer describes no pack");
            }
            JsonObject merged = new JsonObject();
            byUuid(former).forEach((uuid, packMetadata) -> {
                // Nor must a pack lose its name because the answer now lacks part of its description
                if (known.containsKey(uuid) && !describe(uuid, known.get(uuid)).isPresent() && describe(uuid, packMetadata).isPresent()) {
                    known.remove(uuid);
                }
            });
            packs.entrySet().stream().filter(entry -> known.containsValue(entry.getValue()))
                    .forEach(entry -> merged.add(entry.getKey(), entry.getValue()));
            byUuid(former).forEach((uuid, packMetadata) -> {
                if (!known.containsKey(uuid)) {
                    merged.add(merged.has(uuid) ? UUID.randomUUID().toString() : uuid, packMetadata);
                }
            });
            LOGGER.info("Fetched metadata, updating local database");
            // Path may be overridden by system property `studio.db.official`
            writeDatabaseFile(System.getProperty(OFFICIAL_DB_PROP, System.getProperty("user.home") + OFFICIAL_DB_JSON_PATH), merged);
            cachedOfficialDatabase = byUuid(merged);
        } catch (Exception e) {
            // Including an answer that is not the expected JSON, such as the page of a captive portal
            LOGGER.log(Level.SEVERE, "Failed to refresh official metadata database.", e);
        }
    }

    private static JsonObject downloadOfficialDatabase() throws IOException {
        // Get a guest token, then call service to fetch metadata for all packs
        String token = get(LUNII_GUEST_TOKEN_URL, null)
                .getAsJsonObject("response").getAsJsonObject("token").get("server").getAsString();
        return get(LUNII_PACKS_DATABASE_URL, token).getAsJsonObject("response");
    }

    private static JsonObject get(String url, String token) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        connection.setRequestMethod("GET");
        connection.setConnectTimeout(10000);
        connection.setReadTimeout(10000);
        if (token != null) {
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("X-AUTH-TOKEN", token);
        }
        int statusCode = connection.getResponseCode();
        if (statusCode != 200) {
            throw new IOException("Status code: " + statusCode + " from " + url);
        }
        try (Reader reader = new BufferedReader(new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8))) {
            return JsonParser.parseReader(new JsonReader(reader)).getAsJsonObject();
        }
    }

    public void refreshUnofficialMetadata(DatabasePackMetadata meta) {
        refreshUnofficialMetadata(Collections.singletonList(meta));
    }

    /** Replaces or adds the metadata of several packs, writing the file once, or not at all if nothing changed. */
    public synchronized void refreshUnofficialMetadata(Collection<DatabasePackMetadata> packs) {
        // Update unofficial database
        try {
            JsonObject unofficialRoot = readUnofficialDatabase();
            boolean changed = false;
            for (DatabasePackMetadata meta : packs) {
                // Refresh unofficial database only if the pack isn't an official one
                if (this.isOfficialPack(meta.getUuid())) {
                    continue;
                }
                JsonObject value = toJson(meta);
                if (!value.equals(unofficialRoot.get(meta.getUuid()))) {
                    unofficialRoot.add(meta.getUuid(), value);
                    changed = true;
                }
            }
            if (changed) {
                // Write database file
                writeUnofficialDatabase(unofficialRoot);
            }
        } catch (FileNotFoundException e) {
            LOGGER.log(Level.SEVERE, "Missing unofficial metadata database file", e);
        } catch (IOException | JsonParseException | IllegalStateException e) {
            LOGGER.log(Level.SEVERE, "Failed to update unofficial metadata database file", e);
        }
    }

    private static JsonObject toJson(DatabasePackMetadata meta) {
        JsonObject value = new JsonObject();
        value.addProperty("uuid", meta.getUuid());
        if (meta.getTitle() != null) {
            value.addProperty("title", meta.getTitle());
        }
        if (meta.getDescription() != null) {
            value.addProperty("description", meta.getDescription());
        }
        if (meta.getThumbnail() != null) {
            value.addProperty("image", meta.getThumbnail());
        }
        return value;
    }

    public synchronized void cleanUnofficialDatabase() {
        LOGGER.fine("Cleaning unofficial database.");
        // Remove official packs from unofficial metadata database file
        try {
            JsonObject unofficialRoot = readUnofficialDatabase();
            List<String> toClean = new ArrayList<>();
            for (String uuid : unofficialRoot.keySet()) {
                if (this.isOfficialPack(uuid)) {
                    toClean.add(uuid);
                }
            }
            if (toClean.isEmpty()) {
                return;
            }
            for (String uuid : toClean) {
                unofficialRoot.remove(uuid);
            }

            // Write database file
            writeUnofficialDatabase(unofficialRoot);
        } catch (FileNotFoundException e) {
            LOGGER.log(Level.SEVERE, "Missing unofficial metadata database file", e);
        } catch (IOException e) {
            LOGGER.log(Level.SEVERE, "Failed to clean unofficial metadata database file", e);
        }
    }

    /**
     * The unofficial database, parsed again only when the file has changed.
     *
     * <p>Every pack of a listing asks for its metadata, and the file holds the thumbnails of the
     * whole library. The agent writes to it too, from another process, so the file remains the
     * reference and what is kept in memory is only valid for the file it was read from.
     *
     * <p>Callers hold the lock, and write back what they modify.
     */
    private JsonObject readUnofficialDatabase() throws IOException {
        File file = new File(unofficialDatabasePath());
        if (cachedUnofficialDatabase == null || !cachedUnofficialStamp.equals(stamp(file))) {
            cachedUnofficialDatabase = null;
            // Observed first: a change made during the read is then seen the next time
            String stamp = stamp(file);
            JsonObject content = readDatabaseFile(file.getPath());
            cachedUnofficialStamp = stamp;
            cachedUnofficialDatabase = content;
        }
        return cachedUnofficialDatabase;
    }

    private void writeUnofficialDatabase(JsonObject content) throws IOException {
        // Whatever happens next, the file is read again: the content was modified in place
        cachedUnofficialDatabase = null;
        cachedUnofficialStamp = writeDatabaseFile(unofficialDatabasePath(), content);
        cachedUnofficialDatabase = content;
    }

    private static String stamp(File file) {
        return stamp(file.getPath(), file);
    }

    private static String stamp(String databasePath, File file) {
        return databasePath + '|' + file.length() + '|' + file.lastModified();
    }

    /**
     * Files are written in ASCII, so they read the same in any encoding. Those of earlier versions
     * used the default encoding of the machine, which on Windows may not be UTF-8.
     */
    private static JsonObject readDatabaseFile(String databasePath) throws IOException {
        File file = new File(databasePath);
        if (!file.isFile()) {
            throw new FileNotFoundException(databasePath);
        }
        byte[] bytes = Files.readAllBytes(file.toPath());
        String content;
        try {
            content = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException e) {
            content = new String(bytes, Charset.defaultCharset());
        }
        return JsonParser.parseString(content).getAsJsonObject();
    }

    /**
     * Written beside the file, then put in its place: neither a crash nor another process ever sees
     * half a database. The name is unique, since another STUdio may be writing at the same moment.
     *
     * @return the stamp of what was written, and not of what may have replaced it since
     */
    private static synchronized String writeDatabaseFile(String databasePath, JsonObject json) throws IOException {
        Gson gson = new GsonBuilder()
                .setPrettyPrinting()
                .create();
        Path target = Paths.get(databasePath).toAbsolutePath();
        if (Files.exists(target)) {
            // The file itself, when it is reached through a link: replacing the link would unshare it
            target = target.toRealPath();
        }
        Path written = target.resolveSibling(target.getFileName() + "." + UUID.randomUUID() + ".new");
        try {
            try (FileChannel channel = FileChannel.open(written, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
                ByteBuffer content = ByteBuffer.wrap(escapeNonAscii(gson.toJson(json)).getBytes(StandardCharsets.US_ASCII));
                while (content.hasRemaining()) {
                    channel.write(content);
                }
                channel.force(true);
            }
            String stamp = stamp(databasePath, written.toFile());
            try {
                Files.move(written, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(written, target, StandardCopyOption.REPLACE_EXISTING);
            }
            return stamp;
        } finally {
            Files.deleteIfExists(written);
        }
    }

    /** Characters outside ASCII only occur inside JSON strings, where an escape means the same. */
    private static String escapeNonAscii(String json) {
        StringBuilder escaped = new StringBuilder(json.length());
        for (int i = 0; i < json.length(); i++) {
            char c = json.charAt(i);
            if (c < 0x80) {
                escaped.append(c);
            } else {
                escaped.append(String.format("\\u%04x", (int) c));
            }
        }
        return escaped.toString();
    }

}
