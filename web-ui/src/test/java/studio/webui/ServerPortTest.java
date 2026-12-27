/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package studio.webui;

import io.vertx.core.Vertx;
import io.vertx.core.http.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

@DisplayName("Which port, and who holds it")
class ServerPortTest {

    private static final String HOST = MainVerticle.listenHost();

    private Vertx vertx;

    @AfterEach
    void tearDown() throws Exception {
        System.clearProperty(ServerPort.PORT_PROP);
        if (vertx != null) {
            CompletableFuture<Void> closed = new CompletableFuture<>();
            vertx.close(ar -> closed.complete(null));
            closed.get(30, TimeUnit.SECONDS);
        }
    }

    @Test
    @DisplayName("the default applies when nothing is configured")
    void defaultPort() {
        System.clearProperty(ServerPort.PORT_PROP);
        assertEquals(8080, ServerPort.configured(8080));
    }

    @Test
    @DisplayName("studio.port overrides it")
    void configuredPort() {
        System.setProperty(ServerPort.PORT_PROP, " 9090 ");
        assertEquals(9090, ServerPort.configured(8080));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "65536", "http", "80 80"})
    @DisplayName("an unusable value is refused rather than replaced by the default")
    void invalidPort(String value) {
        System.setProperty(ServerPort.PORT_PROP, value);
        assertThrows(IllegalArgumentException.class, () -> ServerPort.configured(8080));
    }

    @Test
    @DisplayName("a free port has no occupant")
    void freePort() throws Exception {
        int port;
        try (ServerSocket socket = new ServerSocket(0)) {
            port = socket.getLocalPort();
        }
        assertEquals(ServerPort.Occupant.NONE, ServerPort.occupantOf(HOST, port));
    }

    @Test
    @DisplayName("a silent listener is another application")
    void silentListener() throws Exception {
        try (ServerSocket socket = new ServerSocket()) {
            socket.bind(new InetSocketAddress(HOST, 0));
            assertEquals(ServerPort.Occupant.OTHER, ServerPort.occupantOf(HOST, socket.getLocalPort()));
        }
    }

    @Test
    @DisplayName("a web server answering 200 to everything is another application too")
    void unrelatedWebServer() throws Exception {
        assertEquals(ServerPort.Occupant.OTHER, ServerPort.occupantOf(HOST, serve("<html>It works!</html>")));
    }

    @Test
    @DisplayName("what answers the version endpoint as STUdio does is STUdio")
    void anotherStudio() throws Exception {
        assertEquals(ServerPort.Occupant.STUDIO,
                ServerPort.occupantOf(HOST, serve("{\"version\":\"0.4.3\",\"timestamp\":\"2026-01-01T00:00:00Z\"}")));
    }

    private int serve(String body) throws Exception {
        vertx = Vertx.vertx();
        CompletableFuture<HttpServer> listening = new CompletableFuture<>();
        vertx.createHttpServer().requestHandler(request -> request.response().end(body))
                .listen(0, HOST, ar -> {
                    if (ar.succeeded()) {
                        listening.complete(ar.result());
                    } else {
                        listening.completeExceptionally(ar.cause());
                    }
                });
        return listening.get(30, TimeUnit.SECONDS).actualPort();
    }
}
