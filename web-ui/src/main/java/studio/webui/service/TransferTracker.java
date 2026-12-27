/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package studio.webui.service;

import io.vertx.core.eventbus.EventBus;
import io.vertx.core.json.JsonObject;
import io.vertx.core.logging.Logger;
import io.vertx.core.logging.LoggerFactory;
import studio.driver.event.TransferProgressListener;
import studio.driver.model.TransferStatus;

import java.nio.file.FileSystemException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tells the web UI how each transfer goes: on the event bus as it happens, and on request afterwards.
 *
 * <p>The bus alone is not enough. It delivers to whoever is subscribed at that moment, and the page
 * can only subscribe once it knows the identifier of the transfer. A transfer refused at once — no
 * room on the card, a folder already there — was over before anyone listened, so the page went on
 * waiting, and refused every other operation meanwhile. The outcome is therefore kept, and the page
 * asks for it until it knows. Events are published, not sent: with two tabs open, both are told.
 */
public class TransferTracker {

    /** Only the last ones are of interest to a page that has just started them. */
    private static final int KEPT_OUTCOMES = 50;

    private final Logger LOGGER = LoggerFactory.getLogger(TransferTracker.class);

    private final EventBus eventBus;

    private final Map<String, JsonObject> outcomes = Collections.synchronizedMap(
            new LinkedHashMap<String, JsonObject>() {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, JsonObject> eldest) {
                    return size() > KEPT_OUTCOMES;
                }
            });

    private final Set<String> running = ConcurrentHashMap.newKeySet();

    public TransferTracker(EventBus eventBus) {
        this.eventBus = eventBus;
    }

    public String start() {
        String transferId = UUID.randomUUID().toString();
        running.add(transferId);
        return transferId;
    }

    public TransferProgressListener listener(String transferId) {
        return new TransferProgressListener() {
            @Override
            public void onProgress(TransferStatus status) {
                progress(transferId, (double) status.getTransferred() / (double) status.getTotal());
            }

            @Override
            public void onComplete(TransferStatus status) {
                LOGGER.info("Transfer " + transferId + ": all bytes transferred.");
            }
        };
    }

    public void progress(String transferId, double progress) {
        LOGGER.debug("Transfer " + transferId + ": " + progress);
        eventBus.publish("storyteller.transfer." + transferId + ".progress", new JsonObject().put("progress", progress));
    }

    /** @param failure what went wrong, or {@code null} for a success */
    public void done(String transferId, Throwable failure) {
        JsonObject outcome = new JsonObject().put("success", failure == null);
        if (failure != null) {
            LOGGER.error("Transfer " + transferId + " failed", failure);
            outcome.put("reason", reason(failure));
        }
        // Kept first: whoever asks after subscribing either finds it here or receives it
        outcomes.put(transferId, outcome);
        running.remove(transferId);
        eventBus.publish("storyteller.transfer." + transferId + ".done", outcome);
    }

    /**
     * {@code done}, with {@code success} and {@code reason} once it is. {@code known} is false for a
     * transfer of a previous run of STUdio, about which nothing will ever be learnt.
     */
    public JsonObject state(String transferId) {
        // In this order: a transfer that ends in between is found among the outcomes
        boolean isRunning = running.contains(transferId);
        JsonObject outcome = outcomes.get(transferId);
        return outcome == null
                ? new JsonObject().put("done", false).put("known", isRunning)
                : outcome.copy().put("done", true).put("known", true);
    }

    /** What was being done, then why it failed: the messages of the causes, without the wrappers. */
    public static String reason(Throwable failure) {
        List<String> messages = new ArrayList<>();
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof CompletionException && cause.getCause() != null) {
                continue;
            }
            // Filesystem exceptions often carry only a path, which explains nothing without their name
            String message = cause instanceof FileSystemException || cause.getMessage() == null
                    ? cause.toString().replaceFirst("^(\\w+\\.)+", "")
                    : cause.getMessage();
            if (messages.stream().noneMatch(known -> known.contains(message))) {
                messages.add(message);
            }
        }
        return String.join(": ", messages);
    }
}
