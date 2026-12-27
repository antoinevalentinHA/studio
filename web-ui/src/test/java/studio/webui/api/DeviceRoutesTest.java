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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import studio.driver.StoryTellerException;
import studio.webui.service.IStoryTellerService;
import studio.webui.service.LibraryService;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Specifications: what the device routes let through to the device, and how they say no. */
class DeviceRoutesTest {

    private static final String UUID = "66666666-7777-8888-9999-aaaaccccdddd";

    @TempDir
    Path root;

    private final List<String> calls = new ArrayList<>();
    private String previousLibrary;
    private Vertx vertx;
    private HttpServer server;

    @BeforeEach
    void start() throws Exception {
        Path library = Files.createDirectories(root.resolve("library"));
        Files.write(library.resolve("pack.zip"), new byte[]{1});
        Files.write(root.resolve("secret"), new byte[]{1});
        previousLibrary = System.getProperty(LibraryService.LOCAL_LIBRARY_PROP);
        System.setProperty(LibraryService.LOCAL_LIBRARY_PROP, library + File.separator);

        IStoryTellerService device = (IStoryTellerService) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{IStoryTellerService.class}, (proxy, method, args) -> {
                    calls.add(method.getName());
                    switch (method.getName()) {
                        case "addPack":
                        case "extractPack":
                            return CompletableFuture.completedFuture(Optional.of("transfer-1"));
                        case "transferState":
                            return new JsonObject().put("done", args[0].equals("transfer-1"));
                        case "deletePack":
                            return CompletableFuture.supplyAsync(() -> {
                                throw new StoryTellerException("Pack not found");
                            });
                        default:
                            throw new UnsupportedOperationException(method.getName());
                    }
                });

        vertx = Vertx.vertx();
        Router router = Router.router(vertx);
        router.route().handler(BodyHandler.create(root.resolve("uploads").toString()));
        router.mountSubRouter("/", DeviceController.apiRouter(vertx, device, new LibraryService(null)));
        router.route().failureHandler(ctx -> ctx.response()
                .setStatusCode(ctx.statusCode())
                .end(ctx.failure() == null ? "" : ctx.failure().getMessage()));
        CompletableFuture<HttpServer> listening = new CompletableFuture<>();
        vertx.createHttpServer().requestHandler(router).listen(0, "127.0.0.1", r -> {
            if (r.succeeded()) {
                listening.complete(r.result());
            } else {
                listening.completeExceptionally(r.cause());
            }
        });
        server = listening.get(10, TimeUnit.SECONDS);
    }

    @AfterEach
    void stop() {
        vertx.close();
        if (previousLibrary == null) {
            System.clearProperty(LibraryService.LOCAL_LIBRARY_PROP);
        } else {
            System.setProperty(LibraryService.LOCAL_LIBRARY_PROP, previousLibrary);
        }
    }

    private HttpResponse<String> send(HttpRequest.Builder request) throws IOException, InterruptedException {
        return HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + server.actualPort() + path);
    }

    private HttpResponse<String> post(String path, JsonObject body) throws IOException, InterruptedException {
        return send(HttpRequest.newBuilder(uri(path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.encode())));
    }

    @Test
    @DisplayName("a library entry is transferred to the device")
    void entryIsTransferred() throws Exception {
        HttpResponse<String> response = post("/addFromLibrary",
                new JsonObject().put("uuid", UUID).put("path", "pack.zip"));

        assertEquals(200, response.statusCode());
        assertEquals("transfer-1", new JsonObject(response.body()).getString("transferId"));
        assertEquals(List.of("addPack"), calls);
    }

    @Test
    @DisplayName("nothing outside the library is ever copied to the device")
    void traversal() throws Exception {
        assertEquals(400, post("/addFromLibrary",
                new JsonObject().put("uuid", UUID).put("path", "../secret")).statusCode());
        assertTrue(calls.isEmpty());
    }

    @Test
    @DisplayName("a library entry is only ever named after a UUID")
    void extractionName() throws Exception {
        for (String driver : List.of("raw", "fs")) {
            for (String uuid : List.of("../outside", "not-a-uuid", "1-1-1-1-1")) {
                assertEquals(400, post("/addToLibrary",
                        new JsonObject().put("uuid", uuid).put("driver", driver)).statusCode(), uuid);
            }
        }
        assertEquals(400, post("/addToLibrary", new JsonObject().put("driver", "fs")).statusCode());
        assertTrue(calls.isEmpty());

        assertEquals(200, post("/addToLibrary",
                new JsonObject().put("uuid", UUID).put("driver", "fs")).statusCode());
    }

    @Test
    @DisplayName("the state of a transfer can be asked for")
    void state() throws Exception {
        assertTrue(new JsonObject(send(HttpRequest.newBuilder(uri("/transfers/transfer-1"))).body()).getBoolean("done"));
    }

    @Test
    @DisplayName("a refusal is explained in the words of its cause")
    void refusal() throws Exception {
        HttpResponse<String> response = post("/removeFromDevice", new JsonObject().put("uuid", UUID));

        assertEquals(500, response.statusCode());
        assertEquals("Pack not found", response.body());
    }
}
