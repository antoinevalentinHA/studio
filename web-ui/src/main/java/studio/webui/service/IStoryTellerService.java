/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package studio.webui.service;

import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;

import java.io.File;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

public interface IStoryTellerService {


    CompletableFuture<Optional<JsonObject>> deviceInfos();

    CompletableFuture<JsonArray> packs();

    CompletableFuture<Optional<String>> addPack(String uuid, File packFile);

    CompletableFuture<Boolean> deletePack(String uuid);

    CompletableFuture<Boolean> reorderPacks(List<String> uuids);

    CompletableFuture<Optional<String>> extractPack(String uuid, File destFile);

    /**
     * Where a transfer stands: {@code done}, then {@code success} and, for a failure, {@code reason}.
     */
    JsonObject transferState(String transferId);

    /**
     * What the device holds that its index does not account for: {@code leftovers} ({@code name},
     * {@code size}, {@code index}, {@code pack} when recognised), {@code missing}, the packs listed
     * without their content, and {@code incomplete}, those which lack files. With an
     * {@code indexProblem}, only {@code restorable}: the packs it can be given back.
     */
    CompletableFuture<JsonObject> check();

    /** Moves a leftover to this computer, and returns the folder it is now in. */
    CompletableFuture<String> setAside(String name);

    /** Gives back to the device its last known list of packs, and returns how many it names. */
    CompletableFuture<Integer> restoreIndex();

    /** Lists again a leftover recognised as a pack this device had. */
    CompletableFuture<Boolean> putBack(String name);

    CompletableFuture<Void> dump(String outputPath);
}
