/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package studio.webui.service.mock;

import io.vertx.core.eventbus.EventBus;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import io.vertx.core.logging.Logger;
import io.vertx.core.logging.LoggerFactory;
import org.apache.commons.io.FileUtils;
import studio.core.v1.model.metadata.StoryPackMetadata;
import studio.core.v1.reader.binary.BinaryStoryPackReader;
import studio.metadata.DatabaseMetadataService;
import studio.webui.service.IStoryTellerService;
import studio.webui.service.TransferTracker;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public class MockStoryTellerService implements IStoryTellerService {

    public static final String MOCKED_DEVICE_PATH = "/.studio/device/";
    private static final int BUFFER_SIZE = 1024 * 1024 * 10;

    private final Logger LOGGER = LoggerFactory.getLogger(MockStoryTellerService.class);

    private final TransferTracker transfers;

    private final DatabaseMetadataService databaseMetadataService;


    public MockStoryTellerService(EventBus eventBus, DatabaseMetadataService databaseMetadataService) {
        this.transfers = new TransferTracker(eventBus);
        this.databaseMetadataService = databaseMetadataService;

        LOGGER.info("Setting up mocked story teller service");

        // Create the mocked device folder if needed
        File libraryFolder = new File(devicePath());
        if (!libraryFolder.exists() || !libraryFolder.isDirectory()) {
            try {
                Files.createDirectories(Paths.get(devicePath()));
            } catch (IOException e) {
                LOGGER.error("Failed to initialize mocked device", e);
                throw new IllegalStateException("Failed to initialize mocked device");
            }
        }
    }

    private String devicePath() {
        return System.getProperty("user.home") + MOCKED_DEVICE_PATH;
    }

    public CompletableFuture<Optional<JsonObject>> deviceInfos() {
        File deviceFolder = new File(devicePath());
        int files = deviceFolder.listFiles().length;
        return CompletableFuture.completedFuture(
                Optional.of(new JsonObject()
                        .put("uuid", "mocked-device")
                        .put("serial", "mocked-serial")
                        .put("firmware", "mocked-version")
                        .put("storage", new JsonObject()
                                .put("size", files)
                                .put("free", 0)
                                .put("taken", files)
                        )
                        .put("error", false)
                )
        );
    }

    public CompletableFuture<JsonArray> packs() {
        // Check that mocked device folder exists
        File deviceFolder = new File(devicePath());
        if (!deviceFolder.exists() || !deviceFolder.isDirectory()) {
            return CompletableFuture.completedFuture(new JsonArray());
        } else {
            // List binary pack files in mocked device folder
            try (Stream<Path> paths = Files.walk(Paths.get(devicePath()))) {
                return CompletableFuture.completedFuture(new JsonArray(
                                paths
                                        .filter(Files::isRegularFile)
                                        .map(path -> this.readBinaryPackFile(path).map(
                                                meta -> this.getPackMetadata(meta, path.getFileName().toString())
                                        ))
                                        .filter(Optional::isPresent)
                                        .map(Optional::get)
                                        .collect(Collectors.toList())
                        )
                );
            } catch (IOException e) {
                LOGGER.error("Failed to read packs from mocked device", e);
                throw new RuntimeException(e);
            }
        }
    }

    private Optional<StoryPackMetadata> readBinaryPackFile(Path path) {
        LOGGER.debug("Reading pack file: " + path.toString());
        // Handle only binary file format
        if (path.toString().endsWith(".pack")) {
            try (FileInputStream fis = new FileInputStream(path.toFile())) {
                LOGGER.debug("Reading binary pack metadata.");
                BinaryStoryPackReader packReader = new BinaryStoryPackReader();
                Optional<StoryPackMetadata> metadata = Optional.of(packReader.readMetadata(fis));
                metadata.map(meta -> {
                    int packSectorSize = (int)Math.ceil((double)path.toFile().length() / 512d);
                    meta.setSectorSize(packSectorSize);
                    return meta;
                });
                return metadata;
            } catch (IOException e) {
                LOGGER.error("Failed to read binary-format pack " + path.toString() + " from mocked device", e);
                return Optional.empty();
            }
        } else if (path.toString().endsWith(".zip")) {
            LOGGER.error("Mocked device should not contain archive-format packs");
            return Optional.empty();
        }

        // Ignore other files
        return Optional.empty();
    }

    public CompletableFuture<Optional<String>> addPack(String uuid, File packFile) {
        // Check that mocked device folder exists
        File deviceFolder = new File(devicePath());
        if (!deviceFolder.exists() || !deviceFolder.isDirectory()) {
            return CompletableFuture.completedFuture(Optional.empty());
        } else {
            String transferId = transfers.start();
            // Perform transfer asynchronously, and send events on eventbus to monitor progress and end of transfer
            Timer timer = new Timer();
            timer.schedule(new TimerTask() {
                @Override
                public void run() {
                    // Make sure the device does not already contain this pack
                    File destFile = new File(devicePath() + "/" + uuid + ".pack");
                    if (destFile.exists()) {
                        transfers.done(transferId, new IOException("Cannot add pack to mocked device because the folder already contains this pack"));
                        return;
                    }
                    try (
                            FileInputStream input = new FileInputStream(packFile);
                            FileOutputStream output = FileUtils.openOutputStream(destFile)
                    ) {
                        long fileSize = packFile.length();
                        final byte[] buffer = new byte[BUFFER_SIZE];
                        long count = 0;
                        int n = 0;
                        while ((n = input.read(buffer)) != -1) {
                            output.write(buffer, 0, n);
                            count += n;
                            double p = count / (double) fileSize;
                            LOGGER.debug("Pack copy progress... " + count + " / " + fileSize + " (" + p + ")");
                            transfers.progress(transferId, p);
                        }
                        transfers.done(transferId, null);
                    } catch (IOException e) {
                        transfers.done(transferId, e);
                    }
                }
            }, 1000);
            return CompletableFuture.completedFuture(Optional.of(transferId));
        }
    }

    public JsonObject transferState(String transferId) {
        return transfers.state(transferId);
    }

    public CompletableFuture<Boolean> deletePack(String uuid) {
        // Check that mocked device folder exists
        File deviceFolder = new File(devicePath());
        if (!deviceFolder.exists() || !deviceFolder.isDirectory()) {
            return CompletableFuture.completedFuture(false);
        } else {
            try {
                File packFile = new File(devicePath() + "/" + uuid + ".pack");
                if (packFile.exists()) {
                    FileUtils.forceDelete(packFile);
                    return CompletableFuture.completedFuture(true);
                } else {
                    LOGGER.error("Cannot remove pack from mocked device because it is not in the folder");
                    return CompletableFuture.completedFuture(false);
                }
            } catch (IOException e) {
                LOGGER.error("Failed to remove pack from mocked device", e);
                return CompletableFuture.completedFuture(false);
            }
        }
    }

    public CompletableFuture<Boolean> reorderPacks(List<String> uuids) {
        // Not supported
        return CompletableFuture.completedFuture(false);
    }

    public CompletableFuture<Optional<String>> extractPack(String uuid, File destFile) {
        // Check that mocked device folder exists
        File deviceFolder = new File(devicePath());
        if (!deviceFolder.exists() || !deviceFolder.isDirectory()) {
            return CompletableFuture.completedFuture(Optional.empty());
        } else {
            String transferId = transfers.start();
            // Perform transfer asynchronously, and send events on eventbus to monitor progress and end of transfer
            Timer timer = new Timer();
            timer.schedule(new TimerTask() {
                @Override
                public void run() {
                    File packFile = new File(devicePath() + "/" + uuid + ".pack");
                    if (packFile.exists()) {
                        // Check that the destination is available
                        if (destFile.exists()) {
                            transfers.done(transferId, new IOException("Cannot extract pack from mocked device because the destination file already exists"));
                            return;
                        }
                        try (
                                FileInputStream input = new FileInputStream(packFile);
                                FileOutputStream output = FileUtils.openOutputStream(destFile)
                        ) {
                            long fileSize = packFile.length();
                            final byte[] buffer = new byte[BUFFER_SIZE];
                            long count = 0;
                            int n = 0;
                            while ((n = input.read(buffer)) != -1) {
                                output.write(buffer, 0, n);
                                count += n;
                                double p = count / (double) fileSize;
                                LOGGER.debug("Pack copy progress... " + count + " / " + fileSize + " (" + p + ")");
                                transfers.progress(transferId, p);
                            }
                            transfers.done(transferId, null);
                        } catch (IOException e) {
                            transfers.done(transferId, e);
                        }
                    } else {
                        transfers.done(transferId, new IOException("Cannot extract pack from mocked device because it is not in the folder"));
                    }
                }
            }, 1000);
            return CompletableFuture.completedFuture(Optional.of(transferId));
        }
    }

    private JsonObject getPackMetadata(StoryPackMetadata packMetadata, String path) {
        JsonObject json = new JsonObject()
                .put("uuid", packMetadata.getUuid())
                .put("format", packMetadata.getFormat())
                .put("version", packMetadata.getVersion())
                .put("path", path);
        Optional.ofNullable(packMetadata.getTitle()).ifPresent(title -> json.put("title", title));
        Optional.ofNullable(packMetadata.getDescription()).ifPresent(desc -> json.put("description", desc));
        Optional.ofNullable(packMetadata.getThumbnail()).ifPresent(thumb -> json.put("image", "data:image/png;base64," + Base64.getEncoder().encodeToString(thumb)));
        Optional.ofNullable(packMetadata.getSectorSize()).ifPresent(size -> json.put("sectorSize", size));
        return databaseMetadataService.getPackMetadata(packMetadata.getUuid())
                .map(metadata -> json
                        .put("title", metadata.getTitle())
                        .put("description", metadata.getDescription())
                        .put("image", metadata.getThumbnail())
                        .put("official", metadata.isOfficial())
                )
                .orElse(json);
    }

    public CompletableFuture<JsonObject> check() {
        return CompletableFuture.completedFuture(new JsonObject()
                .put("leftovers", new JsonArray())
                .put("missing", new JsonArray())
                .put("incomplete", new JsonArray())
                .put("restorable", new JsonArray()));
    }

    public CompletableFuture<String> setAside(String name) {
        return CompletableFuture.failedFuture(new IOException("Not a leftover of this device: " + name));
    }

    public CompletableFuture<Integer> restoreIndex() {
        return CompletableFuture.failedFuture(new IOException("Nothing to restore"));
    }

    public CompletableFuture<Boolean> putBack(String name) {
        return CompletableFuture.failedFuture(new IOException("Not a pack this device had: " + name));
    }

    public CompletableFuture<Void> dump(String outputPath) {
        // Not supported
        return CompletableFuture.completedFuture(null);
    }

}
