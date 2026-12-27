/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package studio.webui.api;

import io.vertx.core.Vertx;
import io.vertx.core.http.HttpServer;
import io.vertx.core.json.JsonObject;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.handler.BodyHandler;
import org.apache.commons.io.FileUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import studio.core.v1.model.ControlSettings;
import studio.core.v1.model.ImageAsset;
import studio.core.v1.model.StageNode;
import studio.core.v1.model.StoryPack;
import studio.core.v1.writer.archive.ArchiveStoryPackWriter;
import studio.metadata.DatabaseMetadataService;
import studio.webui.service.ConversionProvenanceStore;
import studio.webui.service.LibraryService;

import java.io.File;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * What the client is told about a conversion, over a real HTTP server and a real library folder.
 *
 * <p><strong>Specifications.</strong> A conversion that threw used to answer nothing at all: the
 * exception ended the thread it ran on, and the page waited for ever. The client here gives up
 * after a few seconds, so that behaviour fails these tests rather than hanging them.
 */
class LibraryConversionRouteTest {

    private static final String PACK_UUID = "12345678-1234-1234-1234-123456789abc";

    @TempDir
    Path root;

    private final Map<String, String> previousProperties = new HashMap<>();
    private Path library;
    private Vertx vertx;
    private int port;

    @BeforeEach
    void start() throws Exception {
        library = Files.createDirectories(root.resolve("library"));
        Files.createDirectories(root.resolve("tmp"));
        Files.createDirectories(root.resolve("db"));
        setProperty(LibraryService.LOCAL_LIBRARY_PROP, library + File.separator);
        setProperty(LibraryService.TMP_DIR_PROP, root.resolve("tmp") + File.separator);
        setProperty(ConversionProvenanceStore.CONVERSIONS_DB_PROP, root.resolve("db/conversions.json").toString());
        setProperty(DatabaseMetadataService.UNOFFICIAL_DB_PROP, root.resolve("db/unofficial.json").toString());

        vertx = Vertx.vertx();
        Router router = Router.router(vertx);
        router.route().handler(BodyHandler.create(root.resolve("uploads").toString()));
        router.mountSubRouter("/library",
                LibraryController.apiRouter(vertx, new LibraryService(new DatabaseMetadataService(true))));
        CompletableFuture<HttpServer> started = new CompletableFuture<>();
        vertx.createHttpServer().requestHandler(router)
                .listen(0, InetAddress.getLoopbackAddress().getHostAddress(), ar -> {
                    if (ar.succeeded()) {
                        started.complete(ar.result());
                    } else {
                        started.completeExceptionally(ar.cause());
                    }
                });
        port = started.get(10, TimeUnit.SECONDS).actualPort();
    }

    @AfterEach
    void stop() throws Exception {
        CompletableFuture<Void> closed = new CompletableFuture<>();
        vertx.close(ar -> closed.complete(null));
        closed.get(10, TimeUnit.SECONDS);
        previousProperties.forEach((key, value) -> {
            if (value == null) {
                System.clearProperty(key);
            } else {
                System.setProperty(key, value);
            }
        });
    }

    private void setProperty(String key, String value) {
        previousProperties.put(key, System.getProperty(key));
        System.setProperty(key, value);
    }

    private void writeArchive(ImageAsset image) throws Exception {
        StageNode node = new StageNode(PACK_UUID, image, null, null, null,
                new ControlSettings(false, false, false, false, false), null);
        StoryPack pack = new StoryPack(PACK_UUID, false, (short) 1, Collections.singletonList(node), null, false);
        try (OutputStream out = Files.newOutputStream(library.resolve("pack.zip"))) {
            new ArchiveStoryPackWriter().write(pack, out);
        }
    }

    private JsonObject convert(String format) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(
                        URI.create("http://" + InetAddress.getLoopbackAddress().getHostAddress() + ":" + port
                                + "/library/convert"))
                .timeout(Duration.ofSeconds(20))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(new JsonObject()
                        .put("uuid", PACK_UUID).put("path", "pack.zip").put("format", format).encode()))
                .build();
        HttpResponse<String> response = HttpClient.newHttpClient()
                .send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        assertEquals(200, response.statusCode());
        return new JsonObject(response.body());
    }

    @Test
    @DisplayName("a conversion that succeeds names the pack it produced")
    void success() throws Exception {
        writeArchive(null);

        JsonObject answer = convert("fs");

        assertTrue(answer.getBoolean("success"));
        assertTrue(Files.isDirectory(library.resolve(answer.getString("path"))));
    }

    @Test
    @DisplayName("a conversion that fails answers, and names the asset at fault")
    void failure() throws Exception {
        writeArchive(new ImageAsset("image/png", "not an image".getBytes(StandardCharsets.UTF_8), "cover.png"));

        JsonObject answer = convert("fs");

        assertFalse(answer.getBoolean("success"));
        assertTrue(answer.getString("reason").contains("PNG"), answer.encode());
        try (Stream<Path> left = Files.list(root.resolve("tmp"))) {
            assertEquals(0, left.count(), "the temporary folder is cleaned");
        }
        try (Stream<Path> packs = Files.list(library)) {
            assertEquals(1, packs.count(), "only the source is in the library");
        }
    }

    @Test
    @DisplayName("a folder is produced even when the library is on another drive than the temporary folder")
    void libraryOnAnotherDrive() throws Exception {
        // A folder cannot be renamed across file stores. /dev/shm is the one other file store a
        // Linux machine can be expected to have; elsewhere this establishes nothing and is skipped.
        Path otherDrive = Paths.get("/dev/shm");
        assumeTrue(Files.isWritable(otherDrive)
                && !Files.getFileStore(otherDrive).equals(Files.getFileStore(root)));
        Path tmp = Files.createTempDirectory(otherDrive, "studio-test");
        try {
            System.setProperty(LibraryService.TMP_DIR_PROP, tmp + File.separator);
            writeArchive(null);

            JsonObject answer = convert("fs");

            assertTrue(answer.getBoolean("success"), answer.encode());
            assertTrue(Files.isRegularFile(library.resolve(answer.getString("path")).resolve("ni")));
            try (Stream<Path> entries = Files.list(library)) {
                assertEquals(2, entries.count(), "the source and the folder, and nothing of the copy");
            }
        } finally {
            FileUtils.deleteQuietly(tmp.toFile());
        }
    }

    @Test
    @DisplayName("a copy into the library that a crash cut short is not offered as a pack")
    void copyCutShort() throws Exception {
        writeArchive(null);
        String converted = convert("fs").getString("path");
        LibraryService service = new LibraryService(new DatabaseMetadataService(true));
        assertTrue(service.packs().encode().contains(converted));

        Files.move(library.resolve(converted), library.resolve(".copying-" + converted));

        assertFalse(service.packs().encode().contains(converted));
    }
}
