/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package studio.webui.api;

import io.vertx.core.Vertx;
import io.vertx.core.json.Json;
import io.vertx.core.json.JsonObject;
import io.vertx.core.logging.Logger;
import io.vertx.core.logging.LoggerFactory;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.RoutingContext;
import studio.driver.StoryTellerException;
import studio.webui.service.IStoryTellerService;
import studio.webui.service.LibraryService;
import studio.webui.service.TransferTracker;

import java.io.File;
import java.util.List;
import java.util.UUID;

public class DeviceController {

    private static final Logger LOGGER = LoggerFactory.getLogger(DeviceController.class);


    public static Router apiRouter(Vertx vertx, IStoryTellerService storyTellerService, LibraryService libraryService) {
        Router router = Router.router(vertx);

        // Plugged device metadata.
        // blockingHandler, not handler: reading device infos opens and reads `.md` straight off the
        // SD card (and, for a 1.x device, issues libusb transfers). Running that on the event loop
        // meant a slow or stalled volume froze every HTTP request the application served — the UI
        // sat on "Vérification de l'appareil..." with no error and no timeout, and only restarting
        // STUdio cleared it. The same reasoning applies to the three routes below.
        router.get("/infos").blockingHandler(ctx -> {
            storyTellerService.deviceInfos()
                    .whenComplete((maybeDeviceInfos, e) -> {
                        if (e != null) {
                            LOGGER.error("Failed to read device infos", e);
                            fail(ctx, e);
                        } else {
                            maybeDeviceInfos.ifPresentOrElse(
                                    deviceInfos -> ctx.response()
                                            .putHeader("content-type", "application/json")
                                            .end(Json.encode(deviceInfos.put("plugged", true))),
                                    () -> ctx.response()
                                            .putHeader("content-type", "application/json")
                                            .end(Json.encode(new JsonObject().put("plugged", false)))
                            );
                        }
                    });
        });

        // Plugged device packs list
        router.get("/packs").blockingHandler(ctx -> {
            storyTellerService.packs()
                    .whenComplete((devicePacks, e) -> {
                        if (e != null) {
                            LOGGER.error("Failed to read packs from device", e);
                            fail(ctx, e);
                        } else {
                            ctx.response()
                                    .putHeader("content-type", "application/json")
                                    .end(Json.encode(devicePacks));
                        }
                    });
        });

        // Add pack from library to device
        router.post("/addFromLibrary").blockingHandler(ctx -> {
            String uuid = ctx.getBodyAsJson().getString("uuid");
            String packPath = ctx.getBodyAsJson().getString("path");
            // Only ever an entry of the library: what this names is copied onto the device
            File packFile = libraryService.getRawPackFile(packPath).orElse(null);
            if (packFile == null || !isUuid(uuid)) {
                LOGGER.error("Refused to transfer something that is not a pack of the library");
                ctx.fail(400);
                return;
            }
            // Start transfer to device
            storyTellerService.addPack(uuid, packFile)
                    .whenComplete((maybeTransferId, e) -> {
                        if (e != null) {
                            LOGGER.error("Failed to transfer pack to device", e);
                            fail(ctx, e);
                        } else {
                            maybeTransferId
                                    .ifPresentOrElse(
                                            transferId ->
                                                    // Return the transfer id, which is used to monitor transfer progress
                                                    ctx.response()
                                                            .putHeader("content-type", "application/json")
                                                            .end(Json.encode(new JsonObject().put("transferId", transferId))),
                                            () -> {
                                                LOGGER.error("Failed to transfer pack to device");
                                                ctx.fail(500);
                                            }
                                    );
                        }
                    });
        });

        // Where a transfer stands. The outcome is also sent on the event bus, but only to a page that
        // had time to subscribe: this is what it asks once it has.
        router.get("/transfers/:id").handler(ctx -> ctx.response()
                .putHeader("content-type", "application/json")
                .end(Json.encode(storyTellerService.transferState(ctx.request().getParam("id")))));

        // Remove pack from device
        router.post("/removeFromDevice").blockingHandler(ctx -> {
            String uuid = ctx.getBodyAsJson().getString("uuid");
            storyTellerService.deletePack(uuid)
                    .whenComplete((removed, e) -> {
                        if (e != null) {
                            LOGGER.error("Failed to remove pack from device", e);
                            fail(ctx, e);
                        } else {
                            if (removed) {
                                ctx.response()
                                        .putHeader("content-type", "application/json")
                                        .end(Json.encode(new JsonObject().put("success", true)));
                            } else {
                                LOGGER.error("Pack was not removed from device");
                                ctx.fail(500);
                            }
                        }
                    });
        });

        // Reorder packs on device
        router.post("/reorder").blockingHandler(ctx -> {
            List<String> uuids = ctx.getBodyAsJson().getJsonArray("uuids").getList();
            storyTellerService.reorderPacks(uuids)
                    .whenComplete((reordered, e) -> {
                        if (e != null) {
                            LOGGER.error("Failed to reorder packs on device", e);
                            fail(ctx, e);
                        } else {
                            if (reordered) {
                                ctx.response()
                                        .putHeader("content-type", "application/json")
                                        .end(Json.encode(new JsonObject().put("success", true)));
                            } else {
                                LOGGER.error("Failed to reorder packs on device");
                                ctx.fail(500);
                            }
                        }
                    });
        });

        // Add pack from device to library
        router.post("/addToLibrary").handler(ctx -> {
            String uuid = ctx.getBodyAsJson().getString("uuid");
            String driver = ctx.getBodyAsJson().getString("driver");
            // It names the file or folder to create in the library
            if (!isUuid(uuid)) {
                LOGGER.error("Refused to name a library entry after something that is not a UUID");
                ctx.fail(400);
                return;
            }
            // Transfer pack file to library file
            String path = null;
            if ("raw".equalsIgnoreCase(driver)) {
                path = libraryService.libraryPath() + uuid + ".pack";
            } else if ("fs".equalsIgnoreCase(driver)) {
                path = libraryService.libraryPath();
            } else {
                ctx.fail(400);
                return;
            }
            storyTellerService.extractPack(uuid, new File(path))
                    .whenComplete((maybeTransferId, e) -> {
                        if (e != null) {
                            LOGGER.error("Failed to transfer pack from device", e);
                            fail(ctx, e);
                        } else {
                            maybeTransferId
                                    .ifPresentOrElse(
                                            transferId ->
                                                    // Return the transfer id, which is used to monitor transfer progress
                                                    ctx.response()
                                                            .putHeader("content-type", "application/json")
                                                            .end(Json.encode(new JsonObject().put("transferId", transferId))),
                                            () -> {
                                                LOGGER.error("Failed to transfer pack from device");
                                                ctx.fail(500);
                                            }
                                    );
                        }
                    });
        });

        // What the device holds that its index does not account for
        router.get("/check").blockingHandler(ctx -> storyTellerService.check()
                .whenComplete((check, e) -> {
                    if (e != null) {
                        fail(ctx, e);
                    } else {
                        ctx.response().putHeader("content-type", "application/json").end(Json.encode(check));
                    }
                }));

        // Move a leftover from the device to this computer
        router.post("/setAside").blockingHandler(ctx -> storyTellerService.setAside(ctx.getBodyAsJson().getString("name"))
                .whenComplete((path, e) -> {
                    if (e != null) {
                        LOGGER.error("Failed to set aside a leftover of the device", e);
                        fail(ctx, e);
                    } else {
                        ctx.response().putHeader("content-type", "application/json")
                                .end(Json.encode(new JsonObject().put("path", path)));
                    }
                }));

        // Give back to the device its last known list of packs
        router.post("/restoreIndex").blockingHandler(ctx -> storyTellerService.restoreIndex()
                .whenComplete((count, e) -> {
                    if (e != null) {
                        LOGGER.error("Failed to restore the list of packs of the device", e);
                        fail(ctx, e);
                    } else {
                        ctx.response().putHeader("content-type", "application/json")
                                .end(Json.encode(new JsonObject().put("count", count)));
                    }
                }));

        // List again a leftover recognised as a pack this device had
        router.post("/putBack").blockingHandler(ctx -> storyTellerService.putBack(ctx.getBodyAsJson().getString("name"))
                .whenComplete((done, e) -> {
                    if (e != null) {
                        LOGGER.error("Failed to list a pack of the device again", e);
                        fail(ctx, e);
                    } else {
                        ctx.response().putHeader("content-type", "application/json")
                                .end(Json.encode(new JsonObject().put("success", done)));
                    }
                }));

        // Dump important sectors
        router.post("/dump").handler(ctx -> {
            String outputPath = ctx.getBodyAsJson().getString("outputPath");
            // Dump important sector into outputPath
            storyTellerService.dump(outputPath)
                    .whenComplete((done, e) -> {
                        if (e != null) {
                            LOGGER.error("Failed to dump important sectors from device", e);
                            fail(ctx, e);
                        } else {
                            ctx.response()
                                    .putHeader("content-type", "application/json")
                                    .end(Json.encode(new JsonObject().put("success", true)));
                        }
                    });
        });

        return router;
    }

    /** The page shows the message of a refusal as it is, so it gets the explanation without its wrappers. */
    private static void fail(RoutingContext ctx, Throwable e) {
        ctx.fail(500, new StoryTellerException(TransferTracker.reason(e), e));
    }

    private static boolean isUuid(String uuid) {
        try {
            return uuid != null && UUID.fromString(uuid).toString().equalsIgnoreCase(uuid);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
