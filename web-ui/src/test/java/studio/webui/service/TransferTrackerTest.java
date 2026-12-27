/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package studio.webui.service;

import io.vertx.core.Vertx;
import io.vertx.core.json.JsonObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import studio.driver.StoryTellerException;

import java.io.IOException;
import java.nio.file.NoSuchFileException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Specifications: a transfer always ends with an outcome one can still ask for, and a reason. */
class TransferTrackerTest {

    private Vertx vertx;
    private TransferTracker transfers;

    @BeforeEach
    void start() {
        vertx = Vertx.vertx();
        transfers = new TransferTracker(vertx.eventBus());
    }

    @AfterEach
    void stop() {
        vertx.close();
    }

    @Test
    @DisplayName("an outcome published before anyone subscribed is still available")
    void outcomeIsKept() {
        String id = transfers.start();
        assertFalse(transfers.state(id).getBoolean("done"));

        transfers.done(id, new CompletionException(new StoryTellerException("Not enough free space on the device")));

        JsonObject state = transfers.state(id);
        assertTrue(state.getBoolean("done"));
        assertFalse(state.getBoolean("success"));
        assertEquals("Not enough free space on the device", state.getString("reason"));
    }

    @Test
    @DisplayName("the event says the same thing as the state")
    void event() throws Exception {
        String id = transfers.start();
        CompletableFuture<JsonObject> received = new CompletableFuture<>();
        vertx.eventBus().<JsonObject>consumer("storyteller.transfer." + id + ".done", m -> received.complete(m.body()));

        transfers.done(id, new IOException("card full"));

        JsonObject event = received.get(5, TimeUnit.SECONDS);
        assertEquals(new JsonObject().put("success", false).put("reason", "card full"), event);
        assertFalse(event.containsKey("done"), "asking for the state must not alter what is sent");
    }

    @Test
    @DisplayName("every open page is told, not only one of them")
    void severalPages() throws Exception {
        String id = transfers.start();
        CompletableFuture<Object> first = new CompletableFuture<>();
        CompletableFuture<Object> second = new CompletableFuture<>();
        vertx.eventBus().consumer("storyteller.transfer." + id + ".done", m -> first.complete(m.body()));
        vertx.eventBus().consumer("storyteller.transfer." + id + ".done", m -> second.complete(m.body()));

        transfers.done(id, null);

        first.get(5, TimeUnit.SECONDS);
        second.get(5, TimeUnit.SECONDS);
    }

    @Test
    @DisplayName("a transfer that is still running is told apart from one nothing is known about")
    void known() {
        String id = transfers.start();
        assertTrue(transfers.state(id).getBoolean("known"));
        transfers.done(id, null);
        assertTrue(transfers.state(id).getBoolean("known"));
        assertFalse(transfers.state("of a previous run").getBoolean("known"));
    }

    @Test
    @DisplayName("a success carries no reason")
    void success() {
        String id = transfers.start();
        transfers.done(id, null);
        assertTrue(transfers.state(id).getBoolean("success"));
        assertFalse(transfers.state(id).containsKey("reason"));
    }

    @Test
    @DisplayName("an unknown transfer is not done, and old outcomes do not accumulate")
    void bounded() {
        String first = transfers.start();
        transfers.done(first, null);
        for (int i = 0; i < 100; i++) {
            transfers.done(transfers.start(), null);
        }
        assertFalse(transfers.state(first).getBoolean("done"));
        assertFalse(transfers.state("unknown").getBoolean("done"));
    }

    @Test
    @DisplayName("the reason says what was being done and why it failed, without the wrappers")
    void reasons() {
        assertEquals("Failed to copy pack to device: NoSuchFileException: /x/ni",
                TransferTracker.reason(new CompletionException(new StoryTellerException(
                        "Failed to copy pack to device", new NoSuchFileException("/x/ni")))));
        assertEquals("NullPointerException", TransferTracker.reason(new NullPointerException()));
    }
}
