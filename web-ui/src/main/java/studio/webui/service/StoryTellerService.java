/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package studio.webui.service;

import io.vertx.core.eventbus.EventBus;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import io.vertx.core.logging.Logger;
import io.vertx.core.logging.LoggerFactory;
import org.apache.commons.codec.binary.Hex;
import org.usb4java.Device;
import studio.core.v1.Constants;
import studio.driver.model.fs.FsStoryPackInfos;
import studio.driver.model.raw.RawStoryPackInfos;
import studio.driver.raw.LibUsbMassStorageHelper;
import studio.driver.raw.RawStoryTellerAsyncDriver;
import studio.driver.StoryTellerException;
import studio.driver.event.DeviceHotplugEventListener;
import studio.driver.fs.FsStoryTellerAsyncDriver;
import studio.driver.model.fs.PartitionCheck;
import studio.metadata.DatabaseMetadataService;
import studio.metadata.DatabasePackMetadata;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

public class StoryTellerService implements IStoryTellerService {

    private final Logger LOGGER = LoggerFactory.getLogger(StoryTellerService.class);

    private final EventBus eventBus;

    private final DatabaseMetadataService databaseMetadataService;

    private final TransferTracker transfers;

    private RawStoryTellerAsyncDriver driver;
    private FsStoryTellerAsyncDriver fsDriver;
    private Device device;
    private Device fsDevice;


    public StoryTellerService(EventBus eventBus, DatabaseMetadataService databaseMetadataService) {
        this.eventBus = eventBus;
        this.databaseMetadataService = databaseMetadataService;
        this.transfers = new TransferTracker(eventBus);

        LOGGER.info("Setting up story teller driver");
        driver = new RawStoryTellerAsyncDriver();
        fsDriver = new FsStoryTellerAsyncDriver();

        // React when a device with firmware 1.x is plugged or unplugged
        driver.registerDeviceListener(new DeviceHotplugEventListener() {
            @Override
            public void onDevicePlugged(Device device) {
                if (device == null) {
                    LOGGER.error("Device 1.x plugged but got null device");
                    // Send 'failure' event on bus
                    eventBus.publish("storyteller.failure", null);
                } else {
                    LOGGER.info("Device 1.x plugged");
                    StoryTellerService.this.device = device;
                    CompletableFuture.runAsync(() -> driver.getDeviceInfos()
                            .handle((infos, e) -> {
                                if (e != null) {
                                    LOGGER.error("Failed to plug device 1.x", e);
                                    // Send 'failure' event on bus
                                    eventBus.publish("storyteller.failure", null);
                                } else {
                                    JsonObject eventData = new JsonObject()
                                            .put("uuid", infos.getUuid().toString())
                                            .put("serial", infos.getSerialNumber())
                                            .put("firmware", infos.getFirmwareMajor() == -1 ? null : infos.getFirmwareMajor() + "." + infos.getFirmwareMinor())
                                            .put("storage", new JsonObject()
                                                    .put("size", infos.getSdCardSizeInSectors() * (long) LibUsbMassStorageHelper.SECTOR_SIZE)
                                                    .put("free", (infos.getSdCardSizeInSectors() - infos.getUsedSpaceInSectors()) * (long) LibUsbMassStorageHelper.SECTOR_SIZE)
                                                    .put("taken", infos.getUsedSpaceInSectors() * (long) LibUsbMassStorageHelper.SECTOR_SIZE)
                                            )
                                            .put("error", infos.isInError())
                                            .put("driver", "raw");
                                    // Send 'plugged' event on bus
                                    eventBus.publish("storyteller.plugged", eventData);
                                }
                                return null;
                            })
                    );
                }
            }

            @Override
            public void onDeviceUnplugged(Device device) {
                LOGGER.info("Device 1.x unplugged");
                StoryTellerService.this.device = null;
                // Send 'unplugged' event on bus
                eventBus.publish("storyteller.unplugged", null);
            }
        });

        // React when a device with firmware 2.x is plugged or unplugged
        fsDriver.registerDeviceListener(new DeviceHotplugEventListener() {
            @Override
            public void onDevicePlugged(Device device) {
                if (device == null) {
                    LOGGER.error("Device 2.x plugged but got null device");
                    // Send 'failure' event on bus
                    eventBus.publish("storyteller.failure", null);
                } else {
                    LOGGER.info("Device 2.x plugged");
                    StoryTellerService.this.fsDevice = device;
                    CompletableFuture.runAsync(() -> fsDriver.getDeviceInfos()
                            .handle((infos, e) -> {
                                if (e != null) {
                                    LOGGER.error("Failed to plug device 2.x", e);
                                    // Send 'failure' event on bus
                                    eventBus.publish("storyteller.failure", null);
                                } else {
                                    JsonObject eventData = new JsonObject()
                                            .put("uuid", Hex.encodeHexString(infos.getUuid()))
                                            .put("serial", infos.getSerialNumber())
                                            .put("firmware", infos.getFirmwareMajor() + "." + infos.getFirmwareMinor())
                                            .put("storage", new JsonObject()
                                                    .put("size", infos.getSdCardSizeInBytes())
                                                    .put("free", infos.getSdCardSizeInBytes() - infos.getUsedSpaceInBytes())
                                                    .put("taken", infos.getUsedSpaceInBytes())
                                            )
                                            .put("error", false)
                                            .put("driver", "fs");
                                    // Send 'plugged' event on bus
                                    eventBus.publish("storyteller.plugged", eventData);
                                }
                                return null;
                            })
                    );
                }
            }

            @Override
            public void onDeviceUnplugged(Device device) {
                LOGGER.info("Device 2.x unplugged");
                StoryTellerService.this.fsDevice = null;
                // Send 'unplugged' event on bus
                eventBus.publish("storyteller.unplugged", null);
            }
        });
    }

    public CompletableFuture<Optional<JsonObject>> deviceInfos() {
        if (device != null) {
            return deviceInfosV1();
        } else if (fsDevice != null) {
            return deviceInfosV2();
        } else {
            return CompletableFuture.completedFuture(Optional.empty());
        }
    }
    private CompletableFuture<Optional<JsonObject>> deviceInfosV1() {
        return driver.getDeviceInfos()
                .thenApply(infos -> Optional.of(
                        new JsonObject()
                                .put("uuid", infos.getUuid().toString())
                                .put("serial", infos.getSerialNumber())
                                .put("firmware", infos.getFirmwareMajor() == -1 ? null : infos.getFirmwareMajor() + "." + infos.getFirmwareMinor())
                                .put("storage", new JsonObject()
                                        .put("size", infos.getSdCardSizeInSectors() * (long) LibUsbMassStorageHelper.SECTOR_SIZE)
                                        .put("free", (infos.getSdCardSizeInSectors() - infos.getUsedSpaceInSectors()) * (long) LibUsbMassStorageHelper.SECTOR_SIZE)
                                        .put("taken", infos.getUsedSpaceInSectors() * (long) LibUsbMassStorageHelper.SECTOR_SIZE)
                                )
                                .put("error", infos.isInError())
                                .put("driver", "raw")
                        )
                );
    }
    private CompletableFuture<Optional<JsonObject>> deviceInfosV2() {
        return fsDriver.getDeviceInfos()
                .thenApply(infos -> Optional.of(
                        new JsonObject()
                                .put("uuid", Hex.encodeHexString(infos.getUuid()))
                                .put("serial", infos.getSerialNumber())
                                .put("firmware", infos.getFirmwareMajor() + "." + infos.getFirmwareMinor())
                                .put("storage", new JsonObject()
                                        .put("size", infos.getSdCardSizeInBytes())
                                        .put("free", infos.getSdCardSizeInBytes() - infos.getUsedSpaceInBytes())
                                        .put("taken", infos.getUsedSpaceInBytes())
                                )
                                .put("error", false)
                                .put("driver", "fs")
                        )
                );
    }

    public CompletableFuture<JsonArray> packs() {
        if (device != null) {
            return packsV1();
        } else if (fsDevice != null) {
            return packsV2();
        } else {
            return CompletableFuture.completedFuture(new JsonArray());
        }
    }
    private CompletableFuture<JsonArray> packsV1() {
        return driver.getPacksList()
                .thenApply(packs ->
                        new JsonArray(
                                packs.stream()
                                        .map(this::getRawPackMetadata)
                                        .collect(Collectors.toList())
                        )
                );
    }
    private CompletableFuture<JsonArray> packsV2() {
        return fsDriver.getPacksList()
                .thenApply(packs ->
                        new JsonArray(
                                packs.stream()
                                        .map(this::getFsPackMetadata)
                                        .collect(Collectors.toList())
                        )
                );
    }

    public CompletableFuture<Optional<String>> addPack(String uuid, File packFile) {
        if (device != null) {
            return addPackV1(uuid, packFile);
        } else if (fsDevice != null) {
            return addPackV2(uuid, packFile);
        } else {
            return CompletableFuture.completedFuture(Optional.empty());
        }
    }
    private CompletableFuture<Optional<String>> addPackV1(String uuid, File packFile) {
        // Check that the pack is not already on the device
        return driver.getPacksList()
                .thenApply(packs -> {
                    // Look for UUID in packs index
                    Optional<RawStoryPackInfos> matched = packs.stream().filter(p -> p.getUuid().equals(UUID.fromString(uuid))).findFirst();
                    if (matched.isPresent()) {
                        throw new StoryTellerException("The pack is already on the device");
                    } else {

                        String transferId = transfers.start();
                        try {
                            // Create stream on file
                            FileInputStream fis = new FileInputStream(packFile);
                            LOGGER.info("Transferring pack to device: " + packFile.length() + " bytes");
                            int fileSizeInSectors = (int) (packFile.length() / LibUsbMassStorageHelper.SECTOR_SIZE);
                            LOGGER.info("Transferring pack to device: " + fileSizeInSectors + " sectors");
                            driver.uploadPack(fis, fileSizeInSectors, transfers.listener(transferId)).whenComplete((status, t) -> {
                                // Close source file in all cases
                                try {
                                    fis.close();
                                } catch (IOException e) {
                                    LOGGER.error("Failed to close source file.", e);
                                }
                                transfers.done(transferId, t);
                            });
                        } catch (Exception e) {
                            transfers.done(transferId, e);
                        }
                        return Optional.of(transferId);
                    }
                });
    }
    private CompletableFuture<Optional<String>> addPackV2(String uuid, File packFile) {
        // Check that the pack is not already on the device
        return fsDriver.getPacksList()
                .thenApply(packs -> {
                    // Look for UUID in packs index
                    Optional<FsStoryPackInfos> matched = packs.stream().filter(p -> p.getUuid().equals(UUID.fromString(uuid))).findFirst();
                    if (matched.isPresent()) {
                        throw new StoryTellerException("The pack is already on the device");
                    } else {
                        String transferId = transfers.start();
                        try {
                            LOGGER.info("Transferring pack folder to device: " + packFile.getAbsolutePath());
                            fsDriver.uploadPack(uuid, packFile.getAbsolutePath(), transfers.listener(transferId)).whenComplete((status, t) -> transfers.done(transferId, t));
                        } catch (Exception e) {
                            transfers.done(transferId, e);
                        }
                        return Optional.of(transferId);
                    }
                });
    }

    public JsonObject transferState(String transferId) {
        return transfers.state(transferId);
    }

    public CompletableFuture<Boolean> deletePack(String uuid) {
        if (device != null) {
            return driver.deletePack(uuid);
        } else if (fsDevice != null) {
            return fsDriver.deletePack(uuid);
        } else {
            return CompletableFuture.completedFuture(false);
        }
    }

    public CompletableFuture<Boolean> reorderPacks(List<String> uuids) {
        if (device != null) {
            return driver.reorderPacks(uuids);
        } else if (fsDevice != null) {
            return fsDriver.reorderPacks(uuids);
        } else {
            return CompletableFuture.completedFuture(false);
        }
    }

    public CompletableFuture<Optional<String>> extractPack(String uuid, File packFile) {
        if (device != null) {
            return extractPackV1(uuid, packFile);
        } else if (fsDevice != null) {
            return extractPackV2(uuid, packFile);
        } else {
            return CompletableFuture.completedFuture(Optional.empty());
        }
    }
    private CompletableFuture<Optional<String>> extractPackV1(String uuid, File destFile) {
        String transferId = transfers.start();
        // Check that the destination is available
        if (destFile.exists()) {
            return CompletableFuture.failedFuture(new StoryTellerException("The pack is already in the library: " + uuid));
        }
        try {
            // Written under a name the library ignores, until it is complete: interrupted by a crash, it
            // would otherwise look like the pack, and the original could be removed from the device
            Path partial = Paths.get(destFile.getPath() + ".part");
            FileOutputStream fos = new FileOutputStream(partial.toFile());
            driver.downloadPack(uuid, fos, transfers.listener(transferId)).whenComplete((status,t) -> {
                Throwable failure = t;
                try (FileOutputStream complete = fos) {
                    complete.getFD().sync();
                } catch (IOException e) {
                    LOGGER.error("Failed to close destination file.", e);
                    failure = failure == null ? e : failure;
                }
                try {
                    if (failure == null) {
                        Files.move(partial, destFile.toPath());
                    } else {
                        Files.deleteIfExists(partial);
                    }
                } catch (IOException e) {
                    LOGGER.error("Failed to install or remove " + partial, e);
                    failure = failure == null ? e : failure;
                }
                transfers.done(transferId, failure);
            });
        } catch (Exception e) {
            transfers.done(transferId, e);
        }
        return CompletableFuture.completedFuture(Optional.of(transferId));
    }
    private CompletableFuture<Optional<String>> extractPackV2(String uuid, File destFile) {
        String transferId = transfers.start();
        // Check that the destination is available
        if (new File(destFile, uuid).exists()) {
            return CompletableFuture.failedFuture(new StoryTellerException("The pack is already in the library: " + uuid));
        }
        try {
            fsDriver.downloadPack(uuid, destFile.getAbsolutePath(), transfers.listener(transferId)).whenComplete((status, t) -> transfers.done(transferId, t));
        } catch (Exception e) {
            transfers.done(transferId, e);
        }
        return CompletableFuture.completedFuture(Optional.of(transferId));
    }

    public CompletableFuture<JsonObject> check() {
        if (fsDevice == null) {
            return CompletableFuture.completedFuture(describe(new PartitionCheck(List.of(), List.of(), List.of())));
        }
        return fsDriver.checkPartition().thenApply(this::describe);
    }

    private JsonObject describe(PartitionCheck check) {
        JsonArray leftovers = new JsonArray();
        check.getLeftovers().forEach(leftover -> leftovers.add(new JsonObject()
                .put("name", leftover.getName())
                .put("size", leftover.getSizeInBytes())
                .put("index", leftover.isIndex())
                .put("pack", leftover.getUuid() == null ? null : describe(leftover.getUuid()))));
        JsonArray missing = new JsonArray();
        check.getMissingContent().forEach(uuid -> missing.add(describe(uuid)));
        JsonArray incomplete = new JsonArray();
        check.getIncomplete().forEach(pack -> incomplete.add(describe(pack.getUuid()).put("folderName", pack.getFolderName())));
        JsonArray restorable = new JsonArray();
        check.getRestorable().forEach(uuid -> restorable.add(describe(uuid)));
        return new JsonObject()
                .put("restorable", restorable)
                .put("indexProblem", check.getIndexProblem() == null ? null : check.getIndexProblem().name())
                .put("leftovers", leftovers)
                .put("missing", missing)
                .put("incomplete", incomplete);
    }

    private JsonObject describe(UUID uuid) {
        return new JsonObject()
                .put("uuid", uuid.toString())
                .put("title", databaseMetadataService.getPackMetadata(uuid.toString())
                        .map(DatabasePackMetadata::getTitle).orElse(null));
    }

    public CompletableFuture<String> setAside(String name) {
        if (fsDevice == null) {
            return CompletableFuture.failedFuture(new StoryTellerException("No device plugged"));
        }
        Path destination = recoveryFolder();
        return fsDriver.setAside(name, destination).thenApply(done -> destination.toString());
    }

    public CompletableFuture<Integer> restoreIndex() {
        if (fsDevice == null) {
            return CompletableFuture.failedFuture(new StoryTellerException("No device plugged"));
        }
        return fsDriver.restoreIndex(recoveryFolder());
    }

    public CompletableFuture<Boolean> putBack(String name) {
        if (fsDevice == null) {
            return CompletableFuture.failedFuture(new StoryTellerException("No device plugged"));
        }
        return fsDriver.putBack(name);
    }

    /** Dated, so that nothing set aside earlier is ever in the way. */
    private static Path recoveryFolder() {
        String folder = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS"));
        return Paths.get(System.getProperty("user.home"), ".studio", "recovered", folder);
    }

    public CompletableFuture<Void> dump(String outputPath) {
        if (this.device == null) {
            return CompletableFuture.completedFuture(null);
        } else {
            new File(outputPath).mkdirs();
            return driver.dump(outputPath);
        }
    }

    private JsonObject getRawPackMetadata(RawStoryPackInfos pack) {
        return databaseMetadataService.getPackMetadata(pack.getUuid().toString())
                .map(metadata -> new JsonObject()
                        .put("uuid", pack.getUuid().toString())
                        .put("format", Constants.PACK_FORMAT_RAW)
                        .put("version", pack.getVersion())
                        .put("title", metadata.getTitle())
                        .put("description", metadata.getDescription())
                        .put("image", metadata.getThumbnail())
                        .put("sectorSize", pack.getSizeInSectors())
                        .put("official", metadata.isOfficial())
                )
                .orElse(new JsonObject()
                        .put("uuid", pack.getUuid().toString())
                        .put("format", Constants.PACK_FORMAT_RAW)
                        .put("version", pack.getVersion())
                        .put("sectorSize", pack.getSizeInSectors())
                );
    }
    private JsonObject getFsPackMetadata(FsStoryPackInfos pack) {
        return databaseMetadataService.getPackMetadata(pack.getUuid().toString())
                .map(metadata -> new JsonObject()
                        .put("uuid", pack.getUuid().toString())
                        .put("format", Constants.PACK_FORMAT_FS)
                        .put("version", pack.getVersion())
                        .put("title", metadata.getTitle())
                        .put("description", metadata.getDescription())
                        .put("image", metadata.getThumbnail())
                        .put("folderName", pack.getFolderName())
                        .put("sizeInBytes", pack.getSizeInBytes())
                        .put("official", metadata.isOfficial())
                        .put("nightModeAvailable", pack.isNightModeAvailable())
                )
                .orElse(new JsonObject()
                        .put("uuid", pack.getUuid().toString())
                        .put("format", Constants.PACK_FORMAT_FS)
                        .put("version", pack.getVersion())
                        .put("folderName", pack.getFolderName())
                        .put("sizeInBytes", pack.getSizeInBytes())
                );
    }

}
