/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package studio.driver.fs;

import org.apache.commons.codec.binary.Hex;
import org.usb4java.Device;
import studio.core.v1.reader.fs.FsStoryPackReader;
import studio.driver.DeviceVersion;
import studio.driver.LibUsbDetectionHelper;
import studio.driver.model.fs.FsDeviceInfos;
import studio.driver.model.fs.FsDeviceKeyV3;
import studio.driver.model.fs.FsStoryPackInfos;
import studio.driver.model.fs.PartitionCheck;
import studio.driver.StoryTellerException;
import studio.driver.event.DeviceHotplugEventListener;
import studio.driver.event.TransferProgressListener;
import studio.driver.model.TransferStatus;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public class FsStoryTellerAsyncDriver {

    private static final Logger LOGGER = Logger.getLogger(FsStoryTellerAsyncDriver.class.getName());

    private static final String DEVICE_METADATA_FILENAME = ".md";
    private static final String PACK_INDEX_FILENAME = ".pi";
    private static final String TEMPORARY_INDEX_FILENAME = PACK_INDEX_FILENAME + TemporaryFilePackIndexWriter.TEMPORARY_SUFFIX;
    /** {@code .pi} is a bare concatenation of big-endian UUIDs; a valid one is a multiple of this. */
    private static final int PACK_INDEX_RECORD_SIZE = 16;
    private static final String CONTENT_FOLDER = ".content";
    private static final String NODE_INDEX_FILENAME = "ni";
    private static final String NIGHT_MODE_FILENAME = "nm";
    private static final String BOOT_FILENAME = "bt";
    /** Without one of these, a folder is not a pack: a copy that was cut short, for instance. */
    private static final List<String> REQUIRED_FILENAMES = List.of(NODE_INDEX_FILENAME, "li", "ri", "si");
    /** The version, at offset 2, and the offsets the rest of the file is read with. */
    private static final int NODE_INDEX_HEADER_SIZE = 512;
    static final String DOWNLOAD_FOLDER_PREFIX = ".download-";

    // Volatile: written by the libusb detection thread (hotplug callback or active polling), read by
    // the Vert.x threads serving HTTP requests.
    private volatile Device device = null;
    private volatile String partitionMountPoint = null;
    /**
     * The device whose partition is currently being waited for. Set before the search starts and
     * cleared on unplug, which is what lets an unplug cancel a search already in flight.
     */
    private volatile Device awaitingPartitionFor = null;
    private List<DeviceHotplugEventListener> listeners = new ArrayList<>();

    private final DevicePartitionLocator partitionLocator;
    private final PackIndexWriter packIndexWriter;
    private final PackIndexBackups packIndexBackups;

    /**
     * The card an operation started on.
     *
     * <p>An operation can outlive the presence of its device: the computer sleeps, the device is
     * replaced by another one, and the same path now leads to a different card. The path alone would
     * then have the end of the operation, or its cleanup, applied to a card it knows nothing about.
     */
    private final class Card {

        private final String root;
        /** The content of {@code .md}, which holds the serial number and the device key. */
        private final byte[] identity;

        private Card(String root) {
            if (root == null) {
                throw new StoryTellerException("No device plugged");
            }
            this.root = root;
            this.identity = readIdentity();
        }

        private byte[] readIdentity() {
            try {
                return Files.readAllBytes(Paths.get(root, DEVICE_METADATA_FILENAME));
            } catch (IOException e) {
                return null;
            }
        }

        private boolean isUnchanged() {
            return Arrays.equals(identity, readIdentity());
        }

        private void requireUnchanged() {
            if (!isUnchanged()) {
                throw new StoryTellerException("The device was unplugged or replaced during the operation");
            }
        }

        private Path contentFolder(String uuid) {
            return Paths.get(root, CONTENT_FOLDER, computePackFolderName(uuid));
        }
    }

    /** Held from reading the index to replacing it, so that no change is made to an outdated copy. */
    private static final Object PACK_INDEX_LOCK = new Object();

    /** Set to {@code partition} to detect devices without USB. That is also the fallback without libusb. */
    public static final String DETECTION_PROP = "studio.detection";
    private static final String DETECTION_BY_PARTITION = "partition";


    public FsStoryTellerAsyncDriver() {
        this(DevicePartitionLocator.forDeviceMetadataFile(DEVICE_METADATA_FILENAME));
    }

    FsStoryTellerAsyncDriver(DevicePartitionLocator partitionLocator) {
        this(partitionLocator, PackIndexBackups.atDefaultLocation());
    }

    private FsStoryTellerAsyncDriver(DevicePartitionLocator partitionLocator, PackIndexBackups packIndexBackups) {
        this(partitionLocator, new BackedUpPackIndexWriter(new TemporaryFilePackIndexWriter(), packIndexBackups), packIndexBackups);
    }

    FsStoryTellerAsyncDriver(DevicePartitionLocator partitionLocator, PackIndexWriter packIndexWriter, PackIndexBackups packIndexBackups) {
        this.packIndexBackups = packIndexBackups;
        this.partitionLocator = partitionLocator;
        this.packIndexWriter = packIndexWriter;
        if (DETECTION_BY_PARTITION.equalsIgnoreCase(System.getProperty(DETECTION_PROP))) {
            LOGGER.info("Devices are detected by their partition, as requested by " + DETECTION_PROP);
            watchPartitions();
            return;
        }
        // Initialize libusb, handle and propagate hotplug events
        LOGGER.fine("Registering hotplug listener");
        try {
            LibUsbDetectionHelper.initializeLibUsb(DeviceVersion.DEVICE_VERSION_2, new DeviceHotplugEventListener() {
                        @Override
                        public void onDevicePlugged(Device device) {
                            FsStoryTellerAsyncDriver.this.handleDevicePlugged(device);
                        }

                        @Override
                        public void onDeviceUnplugged(Device device) {
                            FsStoryTellerAsyncDriver.this.handleDeviceUnplugged(device);
                        }
                    }
            );
        } catch (StoryTellerException e) {
            LOGGER.log(Level.WARNING, "USB is not available; devices are detected by their partition instead", e);
            watchPartitions();
        }
    }

    private void watchPartitions() {
        // Both files, not only the metadata: this looks at every volume of the computer, all the time
        new PartitionWatcher(DeviceUtils::listMountPoints,
                FsStoryTellerAsyncDriver::identifyDevice,
                this::handlePartitionMounted,
                () -> handleDeviceUnplugged(null)
        ).start();
    }

    /**
     * What tells the device whose partition this is from another one: the content of its metadata.
     *
     * <p>A format STUdio knows is asked for, so that a volume which merely holds files of these names
     * does not hide a device plugged beside it.
     */
    static Optional<String> identifyDevice(String mountPoint) {
        File metadata = new File(mountPoint, DEVICE_METADATA_FILENAME);
        // After an interrupted write the temporary index can be the only one left
        boolean hasIndex = new File(mountPoint, PACK_INDEX_FILENAME).isFile()
                || new File(mountPoint, TEMPORARY_INDEX_FILENAME).isFile();
        if (!metadata.isFile() || !hasIndex || metadata.length() > 4096) {
            return Optional.empty();
        }
        try {
            byte[] content = Files.readAllBytes(metadata.toPath());
            if (content.length < 2) {
                return Optional.empty();
            }
            short version = ByteBuffer.wrap(content).order(ByteOrder.LITTLE_ENDIAN).getShort();
            return isSupportedMetadataVersion(version)
                    ? Optional.of(Hex.encodeHexString(content))
                    : Optional.empty();
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    private static boolean isSupportedMetadataVersion(short version) {
        return version >= 1 && version <= 3 || version >= 6 && version <= 7;
    }

    /** A device known by its partition alone. There is no USB device then, and none is needed. */
    void handlePartitionMounted(String mountPoint) {
        this.partitionMountPoint = mountPoint;
        LOGGER.info("Device ready on " + mountPoint);
        this.listeners.forEach(listener -> listener.onDevicePlugged(null));
    }

    /**
     * Resolves the mounted partition, then publishes the device.
     *
     * <p>Nothing is allowed to escape: this runs inside a {@code CompletableFuture} whose exceptions
     * are only logged, so throwing here used to mean "no device, no message, and no retry until the
     * next plug event" — the device stayed invisible to STUdio even though the OS had mounted it.
     */
    void handleDevicePlugged(Device device) {
        LOGGER.info("Device plugged; waiting for its partition to be mounted");
        this.awaitingPartitionFor = device;
        try {
            Optional<String> mountPoint =
                    partitionLocator.awaitPartition(() -> this.awaitingPartitionFor == device);

            if (this.awaitingPartitionFor != device) {
                // Unplugged while we were waiting. handleDeviceUnplugged already cleared the state.
                LOGGER.info("Device was unplugged before its partition became available");
                return;
            }
            if (!mountPoint.isPresent()) {
                // Already logged by the locator. Deliberately not thrown: the caller only logs.
                this.awaitingPartitionFor = null;
                return;
            }

            this.partitionMountPoint = mountPoint.get();
            this.device = device;
            this.awaitingPartitionFor = null;
            LOGGER.info("Device ready on " + this.partitionMountPoint);
            this.listeners.forEach(listener -> listener.onDevicePlugged(device));
        } catch (Exception e) {
            this.awaitingPartitionFor = null;
            LOGGER.log(Level.SEVERE, "Failed to handle device plug event", e);
        }
    }

    void handleDeviceUnplugged(Device device) {
        if (device != null && !device.equals(this.device) && this.device != null
                && Files.isReadable(Paths.get(this.partitionMountPoint, DEVICE_METADATA_FILENAME))) {
            // Another storyteller. The one in use is still there, with maybe a transfer under way.
            LOGGER.info("Another device was unplugged");
            if (device.equals(this.awaitingPartitionFor)) {
                this.awaitingPartitionFor = null;
            }
            return;
        }
        LOGGER.info("Device unplugged");
        // Cancels any partition search in flight and prevents a stale mount point from surviving.
        this.awaitingPartitionFor = null;
        this.device = null;
        this.partitionMountPoint = null;
        this.listeners.forEach(listener -> listener.onDeviceUnplugged(device));
    }

    /** Visible for tests: the mount point currently considered valid, if any. */
    String getPartitionMountPoint() {
        return partitionMountPoint;
    }


    public void registerDeviceListener(DeviceHotplugEventListener listener) {
        this.listeners.add(listener);
        if (this.partitionMountPoint != null) {
            listener.onDevicePlugged(this.device);
        }
    }


    public CompletableFuture<FsDeviceInfos> getDeviceInfos() {
        if (this.partitionMountPoint == null) {
            return CompletableFuture.failedFuture(new StoryTellerException("No device plugged"));
        }
        FsDeviceInfos infos = new FsDeviceInfos();
        String mdFile = this.partitionMountPoint + File.separator + DEVICE_METADATA_FILENAME;
        LOGGER.finest("Reading device infos from file: " + mdFile);
        // try-with-resources, because the stream must be released on every path out of this method,
        // not just the nominal one. The explicit close() this replaces was skipped by the early
        // return for an unsupported metadata version and by every exception raised while parsing, so
        // a device with an unreadable `.md` leaked one handle per call — and getDeviceInfos runs on
        // every /infos request and at the start of every transfer. On Windows the retained handle
        // keeps `.md` locked. Parsing, version dispatch and error mapping below are unchanged.
        try (FileInputStream deviceMetadataFis = new FileInputStream(mdFile)) {
            // MD file format version
            short mdVersion = readLittleEndianShort(deviceMetadataFis);
            LOGGER.finest("Device metadata format version: " + mdVersion);
            if (mdVersion >= 1 && mdVersion <= 3) {
                this.parseDeviceInfosMeta1to3(infos, deviceMetadataFis);
            } else if (mdVersion >= 6 && mdVersion <= 7) {
                this.parseDeviceInfosMeta6to7(infos, mdVersion, deviceMetadataFis);
            } else {
                return CompletableFuture.failedFuture(new StoryTellerException("Unsupported device metadata format version: " + mdVersion));
            }

            // SD card size and used space
            File mdFd = new File(mdFile);
            long sdCardTotalSpace = mdFd.getTotalSpace();
            long sdCardUsedSpace = mdFd.getTotalSpace() - mdFd.getFreeSpace();
            infos.setSdCardSizeInBytes(sdCardTotalSpace);
            infos.setUsedSpaceInBytes(sdCardUsedSpace);
            LOGGER.fine("SD card size: " + sdCardTotalSpace);
            LOGGER.fine("SD card used space: " + sdCardUsedSpace);
        } catch (Exception e) {
            return CompletableFuture.failedFuture(new StoryTellerException("Failed to read device metadata on partition", e));
        }

        return CompletableFuture.completedFuture(infos);
    }

    private void parseDeviceInfosMeta1to3(FsDeviceInfos infos, FileInputStream deviceMetadataFis) throws IOException {
        // Firmware version
        deviceMetadataFis.skip(4);
        short major = readLittleEndianShort(deviceMetadataFis);
        short minor = readLittleEndianShort(deviceMetadataFis);
        infos.setFirmwareMajor(major);
        infos.setFirmwareMinor(minor);
        LOGGER.fine("Firmware version: " + major + "." + minor);

        // Serial number
        String serialNumber = null;
        long sn = readBigEndianLong(deviceMetadataFis);
        if (sn != 0L && sn != -1L && sn != -4294967296L) {
            serialNumber = String.format("%014d", sn);
            LOGGER.fine("Serial Number: " + serialNumber);
        } else {
            LOGGER.warning("No serial number in SPI");
        }
        infos.setSerialNumber(serialNumber);

        // UUID
        deviceMetadataFis.skip(238);
        byte[] uuid = deviceMetadataFis.readNBytes(256);
        infos.setUuid(uuid);
        LOGGER.fine("UUID: " + Hex.encodeHexString(uuid));
    }

    private void parseDeviceInfosMeta6to7(FsDeviceInfos infos, short mdVersion, FileInputStream deviceMetadataFis) throws IOException {
        // Firmware version
        short major = readAsciiToShort(deviceMetadataFis, 1);
        deviceMetadataFis.skip(1);
        short minor = readAsciiToShort(deviceMetadataFis, 1);
        infos.setFirmwareMajor(major);
        infos.setFirmwareMinor(minor);
        LOGGER.fine("Firmware version: " + major + "." + minor);

        // Serial number
        deviceMetadataFis.skip(21);
        byte[] snBytes = deviceMetadataFis.readNBytes(24);
        String serialNumber = new String(snBytes);
        LOGGER.info("Serial Number: " + serialNumber);
        infos.setSerialNumber(serialNumber);

        byte[] aesKey, aesIv, btFile;
        if (mdVersion == 6) {
            // Construct AES key and IV from serial number
            aesKey = new byte[16];
            System.arraycopy(snBytes, 0, aesKey, 0 , 16);
            aesIv = new byte[16];
            System.arraycopy(snBytes, 16, aesIv, 0 , 8);
            System.arraycopy(snBytes, 0, aesIv, 8 , 8);

            // BT file content
            deviceMetadataFis.skip(14);
            btFile = deviceMetadataFis.readNBytes(32);
        } else {    // v7
            // Construct AES key and IV
            deviceMetadataFis.skip(14);
            aesKey = deviceMetadataFis.readNBytes(16);
            aesIv = deviceMetadataFis.readNBytes(16);

            // BT file content from serial number
            btFile = new byte[32];
            System.arraycopy(snBytes, 0, btFile, 0 , 24);
            System.arraycopy(snBytes, 0, btFile, 24 , 8);
        }

        infos.setDeviceKeyV3(new FsDeviceKeyV3(aesKey, aesIv, btFile));

        // Dummy UUID
        byte[] uuid = new byte[64];
        System.arraycopy(aesKey, 0, uuid, 0 , 16);
        System.arraycopy(aesIv, 0, uuid, 16 , 16);
        System.arraycopy(btFile, 0, uuid, 32 , 32);
        infos.setUuid(uuid);
        LOGGER.fine("UUID: " + Hex.encodeHexString(uuid));
    }

    private short readLittleEndianShort(FileInputStream fis) throws IOException {
        byte[] buffer = new byte[2];
        fis.read(buffer);
        ByteBuffer bb = ByteBuffer.wrap(buffer);
        bb.order(ByteOrder.LITTLE_ENDIAN);
        return bb.getShort();
    }

    private long readBigEndianLong(FileInputStream fis) throws IOException {
        byte[] buffer = new byte[8];
        fis.read(buffer);
        ByteBuffer bb = ByteBuffer.wrap(buffer);
        bb.order(ByteOrder.BIG_ENDIAN);
        return bb.getLong();
    }

    private short readAsciiToShort(FileInputStream fis, int numberBytes) throws IOException {
        return Short.parseShort(new String(fis.readNBytes(numberBytes), StandardCharsets.UTF_8));
    }

    private long readAsciiToLong(FileInputStream fis, int numberBytes) throws IOException {
        return Long.parseLong(new String(fis.readNBytes(numberBytes), StandardCharsets.UTF_8));
    }


    public CompletableFuture<List<FsStoryPackInfos>> getPacksList() {
        if (this.partitionMountPoint == null) {
            return CompletableFuture.failedFuture(new StoryTellerException("No device plugged"));
        }

        return readPackIndex()
                .thenApply(packUUIDs -> {
                    try {
                        LOGGER.fine("Number of packs in index: " + packUUIDs.size());
                        List<FsStoryPackInfos> packs = new ArrayList<>();
                        for (UUID packUUID : packUUIDs) {
                            FsStoryPackInfos packInfos = new FsStoryPackInfos();
                            packInfos.setUuid(packUUID);
                            LOGGER.fine("Pack UUID: " + packUUID.toString());

                            // Compute .content folder (last 4 bytes of UUID)
                            String folderName = computePackFolderName(packUUID.toString());
                            String packFolderPath = this.partitionMountPoint + File.separator + CONTENT_FOLDER + File.separator + folderName;
                            packInfos.setFolderName(folderName);

                            // Open 'ni' file
                            File packFolder = new File(packFolderPath);
                            File nodeIndex = new File(packFolder, NODE_INDEX_FILENAME);
                            if (!nodeIndex.exists()) {
                                // An index entry with nothing behind it is a LOCAL inconsistency, not
                                // a corrupt index: the other packs are intact and must stay listable.
                                // Opening the missing file used to throw and fail the whole listing,
                                // which made one stale entry enough to hide every pack on the device.
                                // Nothing is repaired here — the entry stays in .pi, and whatever is
                                // or is not on the card is left exactly as found.
                                LOGGER.warning("Pack " + packUUID + " is listed in the index but has no readable"
                                        + " content on the device; leaving it out of the list");
                                continue;
                            }
                            if (nodeIndex.length() < Integer.BYTES) {
                                // Too short to hold a version. Same reasoning: this pack is damaged,
                                // the others are not. It is not
                                // silent, the check of the device names it.
                                LOGGER.severe("Pack " + packUUID + " is damaged on the device: its node index"
                                        + " is truncated; leaving it out of the list");
                                continue;
                            }
                            // try-with-resources: the version read below throws on a truncated 'ni',
                            // and the explicit closes this replaces were skipped when it did.
                            short version;
                            try (FileInputStream niFis = new FileInputStream(nodeIndex);
                                 DataInputStream niDis = new DataInputStream(niFis)) {
                                ByteBuffer bb = ByteBuffer.wrap(niDis.readNBytes(512)).order(ByteOrder.LITTLE_ENDIAN);
                                version = bb.getShort(2);
                            }
                            packInfos.setVersion(version);
                            LOGGER.fine("Pack version: " + version);

                            // Night mode is available if file 'nm' exists
                            packInfos.setNightModeAvailable(new File(packFolder, NIGHT_MODE_FILENAME).exists());

                            // Compute folder size
                            packInfos.setSizeInBytes((int) FileUtils.getFolderSize(packFolderPath));

                            packs.add(packInfos);
                        }
                        return packs;
                    } catch (Exception e) {
                        throw new StoryTellerException("Failed to read pack metadata on device partition", e);
                    }
                });
    }

    /**
     * The folders under {@code .content} that no entry of {@code .pi} refers to.
     *
     * <p>Answers one question and only that one: which directories exist there that the index does
     * not reference. It says nothing about where they came from — a delete that could not finish, an
     * upload interrupted after it claimed its destination, another tool, a hand edit — because
     * nothing on the card records that. In particular it does not mean "safe to remove": this method
     * reads, and the driver offers no operation to act on what it finds.
     *
     * <p>Only the folder name is reported, and deliberately so. A {@code .content} folder carries the
     * last eight hex characters of a pack UUID and nothing more, so the full UUID is simply not on
     * the card. The comparison therefore runs one way only — every index entry is turned into the
     * folder name it implies, and the names present are matched against that set. Nothing is ever
     * reconstructed in the other direction.
     *
     * <p>Names are compared without regard to case. The card is FAT32, which does not distinguish
     * case, and a pack folder is opened by the upper-case name its UUID implies; a folder differing
     * only in case is the one the driver would open, so treating it as unreferenced would point at a
     * pack that is in use. A false positive is the costly error here, and this avoids it.
     *
     * @return the names of the unreferenced folders, sorted, or an empty list when there is no
     *         {@code .content} directory at all — never a partial answer standing in for a failure.
     */
    public CompletableFuture<List<String>> getUnreferencedPackContentFolders() {
        if (this.partitionMountPoint == null) {
            return CompletableFuture.failedFuture(new StoryTellerException("No device plugged"));
        }

        String root = this.partitionMountPoint;
        return readPackIndex().thenApply(packUUIDs -> unreferencedFolders(Paths.get(root), packUUIDs));
    }

    private List<String> unreferencedFolders(Path root, List<UUID> packUUIDs) {
        Set<String> referenced = new HashSet<>();
        for (UUID packUUID : packUUIDs) {
            referenced.add(computePackFolderName(packUUID.toString()).toUpperCase(Locale.ROOT));
        }
        referenced.addAll(foldersHiddenByAnotherTool(root));

        List<String> unreferenced = new ArrayList<>();
        Path contentFolder = root.resolve(CONTENT_FOLDER);
        // No `.content` at all is a device with no pack ever written, not a failure. A
        // listing that fails for any other reason is reported rather than flattened into
        // an empty answer, which would read as "nothing to see here".
        if (Files.isDirectory(contentFolder)) {
            try (Stream<Path> entries = Files.list(contentFolder)) {
                entries.filter(Files::isDirectory)
                        .map(entry -> entry.getFileName().toString())
                        .filter(name -> !referenced.contains(name.toUpperCase(Locale.ROOT)))
                        .forEach(unreferenced::add);
            } catch (IOException e) {
                throw new StoryTellerException(
                        "Failed to list pack content folders on device partition", e);
            }
        }
        // Sorted, because the order a filesystem hands back its entries is its own
        // business and callers should not inherit it.
        unreferenced.sort(Comparator.naturalOrder());
        LOGGER.fine("Unreferenced pack content folders: " + unreferenced.size());
        return unreferenced;
    }

    /**
     * Lunii.QT keeps the packs it hides from the device in a second index. Their content is not lost
     * property. The format is that of the main one; anything else there is ignored.
     */
    private Set<String> foldersHiddenByAnotherTool(Path root) {
        Set<String> folders = new HashSet<>();
        Path hidden = root.resolve(PACK_INDEX_FILENAME + ".hidden");
        try {
            if (Files.isRegularFile(hidden) && Files.size(hidden) % PACK_INDEX_RECORD_SIZE == 0) {
                ByteBuffer uuids = ByteBuffer.wrap(Files.readAllBytes(hidden));
                while (uuids.hasRemaining()) {
                    folders.add(computePackFolderName(new UUID(uuids.getLong(), uuids.getLong()).toString()));
                }
            }
        } catch (IOException e) {
            LOGGER.log(Level.WARNING, "Failed to read " + hidden, e);
        }
        return folders;
    }

    /** Folders being filled by an upload: not in the index yet, and not leftovers either. */
    private static final Set<Path> FOLDERS_IN_PROGRESS = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /**
     * Compares the index with what the card holds, without changing anything.
     *
     * <p>Leftovers have no known origin: an interrupted transfer, a removal that could not finish,
     * another tool. Nothing is done about them until someone asks, with {@link #setAside}.
     *
     * <p>All of it rests on the index. When the index itself cannot be trusted, every pack of the
     * device would look like a leftover, so none is named: only the problem is.
     */
    public CompletableFuture<PartitionCheck> checkPartition() {
        if (this.partitionMountPoint == null) {
            return CompletableFuture.failedFuture(new StoryTellerException("No device plugged"));
        }

        return CompletableFuture.supplyAsync(this::checkPartitionNow);
    }

    /** The check itself. Package-private: a test runs it at a precise moment of an upload. */
    PartitionCheck checkPartitionNow() {
        synchronized (PACK_INDEX_LOCK) {
            Path root = Paths.get(this.partitionMountPoint);
            PartitionCheck.IndexProblem problem = indexProblem(root);
            if (problem != null) {
                LOGGER.warning("The pack index of the device cannot be trusted: " + problem);
                return new PartitionCheck(problem, restorableList(root));
            }
            List<UUID> packUUIDs = readPackIndexNow(root.toString());
            List<PartitionCheck.Leftover> leftovers = new ArrayList<>();
            Map<String, UUID> formerPacks = formerPacks(root);
            for (String name : unreferencedFolders(root, packUUIDs)) {
                Path folder = root.resolve(CONTENT_FOLDER).resolve(name);
                if (!isInProgress(folder)) {
                    leftovers.add(new PartitionCheck.Leftover(name, org.apache.commons.io.FileUtils.sizeOfDirectory(folder.toFile()), false,
                            isWhole(folder) ? formerPacks.get(name.toUpperCase(Locale.ROOT)) : null));
                }
            }
            Path temporaryIndex = root.resolve(TEMPORARY_INDEX_FILENAME);
            if (Files.isRegularFile(temporaryIndex)) {
                leftovers.add(new PartitionCheck.Leftover(TEMPORARY_INDEX_FILENAME, temporaryIndex.toFile().length(), true, null));
            }
            List<UUID> missing = new ArrayList<>();
            List<PartitionCheck.Incomplete> incomplete = new ArrayList<>();
            for (UUID uuid : packUUIDs) {
                String name = computePackFolderName(uuid.toString());
                Path folder = root.resolve(CONTENT_FOLDER).resolve(name);
                if (!Files.isDirectory(folder)) {
                    missing.add(uuid);
                } else if (!isInProgress(folder) && !isComplete(folder)) {
                    incomplete.add(new PartitionCheck.Incomplete(uuid, name));
                }
            }
            return new PartitionCheck(leftovers, missing, incomplete);
        }
    }

    /** A folder is claimed by the upper-case name its UUID implies; a listing may show another case. */
    private boolean isInProgress(Path folder) {
        return FOLDERS_IN_PROGRESS.contains(folder.resolveSibling(folder.getFileName().toString().toUpperCase(Locale.ROOT)));
    }

    private static boolean isComplete(Path folder) {
        return REQUIRED_FILENAMES.stream().allMatch(name -> Files.isRegularFile(folder.resolve(name)))
                && folder.resolve(NODE_INDEX_FILENAME).toFile().length() >= NODE_INDEX_HEADER_SIZE;
    }

    /**
     * Whether a folder can be listed again as a pack. The boot file is generated last, so a folder
     * without it is a transfer that did not finish; one with it can still lack files a removal took.
     */
    private static boolean isWhole(Path folder) {
        return isComplete(folder) && Files.isRegularFile(folder.resolve(BOOT_FILENAME));
    }

    /** The UUID each folder name stood for in the lists this device has had. */
    private Map<String, UUID> formerPacks(Path root) {
        Map<String, UUID> packs = new HashMap<>();
        for (List<UUID> list : packIndexBackups.usableLists(root.resolve(PACK_INDEX_FILENAME))) {
            list.forEach(uuid -> packs.putIfAbsent(computePackFolderName(uuid.toString()), uuid));
        }
        return packs;
    }

    /**
     * The latest list known for this device, without the packs it no longer holds.
     *
     * <p>That is the temporary index when an interrupted write left a complete one, and otherwise the
     * latest copy kept on this computer. A temporary index that is only the beginning of that copy may
     * have been cut between two packs: the copy is taken.
     */
    private List<UUID> restorableList(Path root) {
        List<List<UUID>> known = new ArrayList<>(packIndexBackups.usableLists(root.resolve(PACK_INDEX_FILENAME)));
        try {
            List<UUID> temporary = PackIndexBackups.usableList(root.resolve(TEMPORARY_INDEX_FILENAME));
            if (known.isEmpty() || known.get(0).size() <= temporary.size()
                    || !known.get(0).subList(0, temporary.size()).equals(temporary)) {
                known.add(0, temporary);
            }
        } catch (IOException e) {
            LOGGER.log(Level.WARNING, "Failed to read the temporary index", e);
        }
        return known.stream()
                .map(list -> list.stream().distinct()
                        .filter(uuid -> isWhole(root.resolve(CONTENT_FOLDER).resolve(computePackFolderName(uuid.toString()))))
                        .collect(Collectors.toList()))
                .filter(list -> !list.isEmpty())
                .findFirst().orElse(List.of());
    }

    /**
     * Gives a device whose index is damaged the list its last check proposed.
     *
     * <p>Whatever the card holds in its place is kept: the index is copied to this computer like before
     * any change, and so is the temporary one before it is removed.
     *
     * @param destination where on this computer the temporary index goes, if there is one; must not exist
     * @return how many packs are listed again
     */
    public CompletableFuture<Integer> restoreIndex(Path destination) {
        // The partition is enough: a device can be detected by it, without USB
        if (this.partitionMountPoint == null) {
            return CompletableFuture.failedFuture(new StoryTellerException("No device plugged"));
        }

        return CompletableFuture.supplyAsync(() -> {
            synchronized (PACK_INDEX_LOCK) {
                Card card = new Card(this.partitionMountPoint);
                Path root = Paths.get(card.root);
                PartitionCheck check = checkPartitionNow();
                if (check.getIndexProblem() == null || check.getRestorable().isEmpty()) {
                    throw new StoryTellerException("There is no list of packs to restore on this device");
                }
                Path temporaryIndex = root.resolve(TEMPORARY_INDEX_FILENAME);
                if (Files.isRegularFile(temporaryIndex)) {
                    try {
                        if (!PackIndexBackups.usableList(temporaryIndex).isEmpty()) {
                            // It may be the only full list. Should the next step fail, the check finds it again
                            packIndexBackups.save(temporaryIndex);
                        }
                    } catch (IOException e) {
                        throw new StoryTellerException("Failed to keep the list of packs on this computer", e);
                    }
                    moveToComputer(card, temporaryIndex, destination);
                }
                card.requireUnchanged();
                writePackIndex(card.root, check.getRestorable()).join();
                LOGGER.info("Restored the list of packs: " + check.getRestorable().size());
                return check.getRestorable().size();
            }
        });
    }

    /** Lists again, after the others, a leftover the check has recognised as a pack this device had. */
    public CompletableFuture<Boolean> putBack(String name) {
        // The partition is enough: a device can be detected by it, without USB
        if (this.partitionMountPoint == null) {
            return CompletableFuture.failedFuture(new StoryTellerException("No device plugged"));
        }

        return CompletableFuture.supplyAsync(() -> {
            synchronized (PACK_INDEX_LOCK) {
                Card card = new Card(this.partitionMountPoint);
                UUID uuid = checkPartitionNow().getLeftovers().stream()
                        .filter(leftover -> leftover.getName().equals(name) && leftover.getUuid() != null)
                        .map(PartitionCheck.Leftover::getUuid)
                        .findFirst().orElseThrow(() -> new StoryTellerException("Not a pack this device had: " + name));
                List<UUID> packUUIDs = readPackIndexNow(card.root);
                packUUIDs.add(uuid);
                card.requireUnchanged();
                return writePackIndex(card.root, packUUIDs).join();
            }
        });
    }

    /**
     * What makes the index unfit to tell a pack from a leftover, or {@code null}.
     *
     * <p>An unplugged FAT32 card can keep the size of a file and lose its content, or the reverse: an
     * index full of zeros, or empty. Both are a whole number of records. An empty one is ordinary on a
     * device without any content, and only there.
     */
    private PartitionCheck.IndexProblem indexProblem(Path root) {
        byte[] index;
        try {
            index = Files.readAllBytes(root.resolve(PACK_INDEX_FILENAME));
        } catch (IOException e) {
            return PartitionCheck.IndexProblem.UNREADABLE;
        }
        if (index.length % PACK_INDEX_RECORD_SIZE != 0) {
            return PartitionCheck.IndexProblem.DAMAGED;
        }
        List<UUID> packUUIDs = readPackIndexNow(root.toString());
        if (packUUIDs.contains(new UUID(0, 0))) {
            return PartitionCheck.IndexProblem.DAMAGED;
        }
        if (packUUIDs.isEmpty() && unreferencedFolders(root, packUUIDs).stream()
                .anyMatch(name -> !isInProgress(root.resolve(CONTENT_FOLDER).resolve(name)))) {
            return PartitionCheck.IndexProblem.EMPTY;
        }
        return null;
    }

    /**
     * Moves a leftover, or the folder of an incomplete pack, off the card and onto the computer.
     *
     * <p>It is copied, the copy is compared byte for byte with the original and flushed, and only then
     * is the original removed. If anything fails before that, the card has not been touched. Since the
     * origin is unknown, nothing is ever simply deleted.
     *
     * @param name a leftover or an incomplete folder, as named by {@link #checkPartition}
     * @param destination a folder of the computer that does not exist yet
     */
    public CompletableFuture<Void> setAside(String name, Path destination) {
        if (this.partitionMountPoint == null) {
            return CompletableFuture.failedFuture(new StoryTellerException("No device plugged"));
        }

        return CompletableFuture.runAsync(() -> setAsideNow(name, destination));
    }

    void setAsideNow(String name, Path destination) {
        synchronized (PACK_INDEX_LOCK) {
            Card card = new Card(this.partitionMountPoint);
            Path root = Paths.get(card.root);
            // Checked again: the card may have changed since the check that named it
            PartitionCheck check = checkPartitionNow();
            if (check.getLeftovers().stream().noneMatch(leftover -> leftover.getName().equals(name))
                    && check.getIncomplete().stream().noneMatch(incomplete -> incomplete.getFolderName().equals(name))) {
                throw new StoryTellerException("Not a leftover of this device: " + name);
            }
            boolean index = TEMPORARY_INDEX_FILENAME.equals(name);
            moveToComputer(card, index ? root.resolve(name) : root.resolve(CONTENT_FOLDER).resolve(name), destination);
        }
    }

    private void moveToComputer(Card card, Path source, Path destination) {
        String name = source.getFileName().toString();
        try {
            Files.createDirectories(destination.getParent());
            Files.createDirectory(destination);
            try {
                copyAndCompare(source, destination.resolve(name));
                flushToDisk(destination);
                card.requireUnchanged();
            } catch (IOException | RuntimeException e) {
                removeOwnFolder(destination.toFile(), e);
                throw e;
            }
        } catch (IOException e) {
            throw new StoryTellerException("Failed to set aside " + name + "; the device was not changed", e);
        }
        try {
            if (Files.isDirectory(source)) {
                org.apache.commons.io.FileUtils.deleteDirectory(source.toFile());
            } else {
                Files.delete(source);
            }
        } catch (IOException e) {
            throw new StoryTellerException("A complete copy of " + name + " is in " + destination
                    + ", but it could not be entirely removed from the device", e);
        }
        LOGGER.info("Moved " + source + " to " + destination);
    }

    private void copyAndCompare(Path source, Path copy) throws IOException {
        List<Path> paths;
        try (Stream<Path> walk = Files.walk(source)) {
            paths = walk.collect(Collectors.toList());
        }
        for (Path path : paths) {
            Path target = copy.resolve(source.relativize(path).toString());
            if (Files.isDirectory(path)) {
                Files.createDirectories(target);
            } else {
                Files.copy(path, target);
                if (!org.apache.commons.io.FileUtils.contentEquals(path.toFile(), target.toFile())) {
                    throw new IOException("The copy differs from the original: " + path);
                }
            }
        }
    }

    private CompletableFuture<List<UUID>> readPackIndex() {
        return CompletableFuture.supplyAsync(() -> readPackIndexNow(this.partitionMountPoint));
    }

    private List<UUID> readPackIndexNow(String root) {
        String piFile = root + File.separator + PACK_INDEX_FILENAME;
        LOGGER.finest("Reading packs index from file: " + piFile);

        byte[] index;
        try {
            // Read the index in one go. readAllBytes owns and closes its own channel on every
            // path — the previous loop closed its stream only when the read completed normally —
            // and having the whole file in hand is what makes the framing check below exact.
            // The index is 16 bytes per pack, so this stays in the kilobytes.
            index = Files.readAllBytes(Paths.get(piFile));
        } catch (Exception e) {
            throw new StoryTellerException("Failed to read pack index on device partition", e);
        }

        // The index is the only authority on what the device holds, and it cannot be rebuilt
        // from the card. A file that is not a whole number of records is structurally invalid:
        // the previous loop read a partial record into a reused buffer and turned the leftover
        // bytes into a pack UUID that was never written. Report it; do not repair it.
        if (index.length % PACK_INDEX_RECORD_SIZE != 0) {
            throw new StoryTellerException("Invalid pack index on device partition: " + index.length
                    + " bytes is not a whole number of " + PACK_INDEX_RECORD_SIZE + "-byte records");
        }

        List<UUID> packUUIDs = new ArrayList<>();
        ByteBuffer bb = ByteBuffer.wrap(index);
        while (bb.hasRemaining()) {
            long high = bb.getLong();
            long low = bb.getLong();
            packUUIDs.add(new UUID(high, low));
        }
        return packUUIDs;
    }


    public CompletableFuture<Boolean> reorderPacks(List<String> uuids) {
        if (this.partitionMountPoint == null) {
            return CompletableFuture.failedFuture(new StoryTellerException("No device plugged"));
        }

        Card card = new Card(this.partitionMountPoint);
        return CompletableFuture.supplyAsync(() -> {
            synchronized (PACK_INDEX_LOCK) {
                List<UUID> packUUIDs = readPackIndexNow(card.root);
                try {
                    boolean allUUIDsAreOnDevice = uuids.stream().allMatch(uuid -> packUUIDs.stream().anyMatch(p -> p.equals(UUID.fromString(uuid))));
                    if (allUUIDsAreOnDevice) {
                        // Reorder list according to uuids list
                        packUUIDs.sort(Comparator.comparingInt(p -> uuids.indexOf(p.toString())));
                    } else {
                        throw new StoryTellerException("Packs on device do not match UUIDs");
                    }
                } catch (Exception e) {
                    throw new StoryTellerException("Failed to read pack metadata on device partition", e);
                }
                // Write pack index
                card.requireUnchanged();
                return writePackIndex(card.root, packUUIDs).join();
            }
        });
    }

    public CompletableFuture<Boolean> deletePack(String uuid) {
        if (this.partitionMountPoint == null) {
            return CompletableFuture.failedFuture(new StoryTellerException("No device plugged"));
        }

        Card card = new Card(this.partitionMountPoint);
        return CompletableFuture.supplyAsync(() -> {
            synchronized (PACK_INDEX_LOCK) {
                List<UUID> packUUIDs = readPackIndexNow(card.root);
                try {
                    // Look for UUID in packs index
                    Optional<UUID> matched = packUUIDs.stream().filter(p -> p.equals(UUID.fromString(uuid))).findFirst();
                    if (!matched.isPresent()) {
                        throw new StoryTellerException("Pack not found");
                    }
                    LOGGER.fine("Found pack with uuid: " + uuid);
                    // Remove from index
                    packUUIDs.remove(matched.get());
                } catch (Exception e) {
                    throw new StoryTellerException("Failed to read pack metadata on device partition", e);
                }
                // Write pack index
                card.requireUnchanged();
                writePackIndex(card.root, packUUIDs).join();
                // A folder carries only the end of the UUID: another pack of the index can use it too
                String folderName = computePackFolderName(uuid);
                if (packUUIDs.stream().anyMatch(p -> computePackFolderName(p.toString()).equals(folderName))) {
                    LOGGER.warning("Keeping pack folder " + folderName + ": the index still refers to it");
                    return true;
                }
                LOGGER.fine("Removing pack folder: " + folderName);
                try {
                    card.requireUnchanged();
                    org.apache.commons.io.FileUtils.deleteDirectory(card.contentFolder(uuid).toFile());
                    return true;
                } catch (IOException e) {
                    throw new StoryTellerException("Failed to delete pack folder on device partition", e);
                }
            }
        });
    }

    /**
     * Hands the index off to the {@link PackIndexWriter}, and keeps the async and error contract the
     * callers already rely on: a completed future carrying {@code true}, or a failed one carrying a
     * {@link StoryTellerException} wrapping the original cause. How the file is actually replaced is
     * no longer this class's business.
     */
    private CompletableFuture<Boolean> writePackIndex(String root, List<UUID> packUUIDs) {
        try {
            packIndexWriter.write(root + File.separator + PACK_INDEX_FILENAME, packUUIDs);
            return CompletableFuture.completedFuture(true);
        } catch (Exception e) {
            return CompletableFuture.failedFuture(new StoryTellerException("Failed to write pack index on device partition", e));
        }
    }


    public CompletableFuture<TransferStatus> downloadPack(String uuid, String outputPath, TransferProgressListener listener) {
        if (this.partitionMountPoint == null) {
            return CompletableFuture.failedFuture(new StoryTellerException("No device plugged"));
        }

        Card card = new Card(this.partitionMountPoint);
        return CompletableFuture.supplyAsync(() -> readPackIndexNow(card.root))
                .thenCompose(packUUIDs -> getDeviceInfos()
                        .thenCompose(deviceInfos -> CompletableFuture.supplyAsync(() -> {
                    // Look for UUID in packs index
                    Optional<UUID> matched = packUUIDs.stream().filter(p -> p.equals(UUID.fromString(uuid))).findFirst();
                    if (matched.isPresent()) {
                        LOGGER.fine("Found pack with uuid: " + uuid);

                        // Generate folder name
                        String sourceFolder = card.contentFolder(uuid).toString();
                        LOGGER.finest("Downloading pack folder: " + sourceFolder);

                        if (Files.exists(Paths.get(sourceFolder))) {
                            try {
                                return downloadFolder(card, sourceFolder, Paths.get(outputPath, uuid), deviceInfos, listener);
                            } catch (IOException e) {
                                throw new StoryTellerException("Failed to copy pack from device", e);
                            }
                        } else {
                            throw new StoryTellerException("Pack folder not found");
                        }
                    } else {
                        throw new StoryTellerException("Pack not found");
                    }
                })));
    }

    /**
     * Copies a pack next to its destination first, and gives it its name once it is complete.
     *
     * <p>Interrupted by a crash or a power cut, a copy made in place would stay there under the name of
     * the pack, look like it, and be taken for it when deciding to remove the original from the device.
     * It is one level down in the working folder, which keeps the library from listing it.
     */
    private TransferStatus downloadFolder(Card card, String sourceFolder, Path destFolder, FsDeviceInfos deviceInfos, TransferProgressListener listener) throws IOException {
        Files.createDirectories(destFolder.getParent());
        if (Files.exists(destFolder)) {
            throw new FileAlreadyExistsException(destFolder.toString());
        }
        Path working = destFolder.resolveSibling(DOWNLOAD_FOLDER_PREFIX + destFolder.getFileName());
        // Only an interrupted download leaves one, and its content is still on the device
        org.apache.commons.io.FileUtils.deleteDirectory(working.toFile());
        try {
            Path copy = Files.createDirectories(working.resolve(destFolder.getFileName()));
            TransferStatus status = copyPackFolder(sourceFolder, copy.toFile(), deviceInfos, false, card::requireUnchanged, listener);
            Files.move(copy, destFolder);
            Files.delete(working);
            return status;
        } catch (IOException | RuntimeException e) {
            removeOwnFolder(working.toFile(), e);
            throw e;
        }
    }

    public CompletableFuture<TransferStatus> uploadPack(String uuid, String inputPath, TransferProgressListener listener) {
        if (this.partitionMountPoint == null) {
            return CompletableFuture.failedFuture(new StoryTellerException("No device plugged"));
        }

        Card card = new Card(this.partitionMountPoint);
        PartitionCheck.IndexProblem problem = indexProblem(Paths.get(card.root));
        if (problem == PartitionCheck.IndexProblem.UNREADABLE || problem == PartitionCheck.IndexProblem.DAMAGED) {
            // Found out now rather than when the pack, already copied, has to be listed in it
            return CompletableFuture.failedFuture(new StoryTellerException(
                    "The list of packs of the device cannot be used (" + problem + "): nothing can be added to it"));
        }
        try {
            // Check free space. The estimate is in bytes the transfer is known to add: the source
            // sizes it used to sum are neither what lands on the device nor all of it.
            long currentIndexBytes = new File(card.root + File.separator + PACK_INDEX_FILENAME).length();
            long requiredBytes;
            try {
                requiredBytes = PackTransferSizeEstimator.additionalBytesForUpload(Paths.get(inputPath), currentIndexBytes);
            } catch (ArithmeticException overflow) {
                // An estimate too large to represent is refused rather than wrapped into a small
                // number that would read as "plenty of room".
                throw new StoryTellerException("Not enough free space on the device", overflow);
            }
            LOGGER.finest("Pack transfer needs at least " + requiredBytes + " additional bytes");
            String mdFile = card.root + File.separator + DEVICE_METADATA_FILENAME;
            File mdFd = new File(mdFile);
            if (!hasEnoughFreeSpace(mdFd.getFreeSpace(), requiredBytes)) {
                throw new StoryTellerException("Not enough free space on the device");
            }

            // Generate folder name
            String folderName = card.contentFolder(uuid).toString();
            LOGGER.fine("Uploading pack to folder: " + folderName);

            // Claim the destination before anything is transferred into it. `.content` is shared by
            // every pack, so its existence is normal and it is created if missing; the pack's own
            // folder is created exclusively, which decides here, once and atomically, whether this
            // upload owns it. `mkdirs()` answered the same question and threw the answer away, so a
            // folder that was already there was written into as if it were ours.
            Path destFolderPath = Paths.get(folderName);
            try {
                Files.createDirectories(destFolderPath.getParent());
                Files.createDirectory(destFolderPath);
            } catch (FileAlreadyExistsException preexisting) {
                if (isInProgress(destFolderPath)) {
                    return CompletableFuture.failedFuture(new StoryTellerException(
                            "This pack is already being transferred to the device. Do not unplug it."));
                }
                // Not ours. It could be the residue of an interrupted upload, of a delete that could
                // not remove it, of another tool or of a hand edit, and nothing here can tell which.
                // Writing into it would merge two packs into one folder and index the result as valid;
                // emptying it would destroy content whose provenance we do not know.
                LOGGER.warning("Refusing to upload the pack: a destination folder already exists at "
                        + folderName + ", and it was not created by this operation");
                return CompletableFuture.failedFuture(new StoryTellerException(
                        "A pack content folder already exists on the device partition: " + folderName
                                + ". It was not created by this operation, so the upload was refused rather"
                                + " than written into it: merging the pack into an existing or partial folder,"
                                + " or emptying it, would risk content whose origin is not known. Nothing was"
                                + " read, written or removed. The check of the device can move it to this"
                                + " computer.", preexisting));
            }
            // From here the folder is ours, and every failure below removes it again: left behind, it
            // would take up room under no name and make every later upload of this pack refuse.
            File destFolder = destFolderPath.toFile();
            FOLDERS_IN_PROGRESS.add(destFolderPath);
            // Copy folder with progress tracking
            return getDeviceInfos().thenCompose(deviceInfos ->
                    CompletableFuture.supplyAsync(() -> {
                        try {
                            return copyPackFolder(inputPath, destFolder, deviceInfos, true, card::requireUnchanged, new TransferProgressListener() {
                                @Override
                                public void onProgress(TransferStatus status) {
                                    if (listener != null) {
                                        listener.onProgress(status);
                                    }
                                }

                                @Override
                                public void onComplete(TransferStatus status) {
                                    // Not calling listener because the pack must be added to the index
                                }
                            });
                        } catch (IOException e) {
                            throw new StoryTellerException("Failed to copy pack from device", e);
                        }
                    })).whenComplete((status, failure) -> {
                        if (failure != null && card.isUnchanged()) {
                            removeOwnFolder(destFolder, failure);
                        }
                    }).thenCompose(status -> addToPackIndex(card, UUID.fromString(uuid))
                        .whenComplete((ok, failure) -> {
                            if (failure != null) {
                                removeOwnFolderUnlessIndexed(card, destFolder, UUID.fromString(uuid), failure);
                            }
                        })
                        .thenApply(ok -> {
                            if (listener != null) {
                                listener.onComplete(status);
                            }
                            return status;
                        })).whenComplete((status, failure) -> FOLDERS_IN_PROGRESS.remove(destFolderPath));
        } catch (IOException e) {
            throw new StoryTellerException("Failed to copy pack to device", e);
        }
    }

    /**
     * Finally, adds the pack to the index — unless it is already there.
     *
     * <p>It is there when its content had disappeared from the card: the listing leaves such an entry
     * out, so the pack can be added again, and what was missing is precisely the content. A second
     * entry would show the pack twice on the device.
     */
    private CompletableFuture<Boolean> addToPackIndex(Card card, UUID uuid) {
        return CompletableFuture.supplyAsync(() -> {
            synchronized (PACK_INDEX_LOCK) {
                List<UUID> packUUIDs = readPackIndexNow(card.root);
                if (packUUIDs.contains(uuid)) {
                    LOGGER.info("Pack " + uuid + " was already listed in the index; its content is back");
                    return true;
                }
                packUUIDs.add(uuid);
                card.requireUnchanged();
                return writePackIndex(card.root, packUUIDs).join();
            }
        });
    }

    /**
     * Removes the destination folder this operation created, after it failed.
     *
     * <p>Only ever called with a folder created exclusively by the same operation, which is what makes
     * removing it safe. If the removal fails too — the device was unplugged, typically — the folder
     * stays, and the original failure is still the one reported.
     */
    private void removeOwnFolder(File folder, Throwable primaryFailure) {
        try {
            LOGGER.info("Removing what this failed transfer had copied: " + folder);
            org.apache.commons.io.FileUtils.deleteDirectory(folder);
        } catch (IOException | RuntimeException cleanupFailure) {
            LOGGER.log(Level.WARNING, "Failed to remove the folder of a failed transfer: " + folder, cleanupFailure);
            primaryFailure.addSuppressed(cleanupFailure);
        }
    }

    /**
     * After a failed index write, what counts is what the index says now. A pack it lists keeps its
     * content, and an index that cannot be read establishes nothing, so the content stays then too.
     */
    private void removeOwnFolderUnlessIndexed(Card card, File folder, UUID uuid, Throwable primaryFailure) {
        try {
            if (card.isUnchanged() && !readPackIndexNow(card.root).contains(uuid)) {
                removeOwnFolder(folder, primaryFailure);
            }
        } catch (RuntimeException unreadable) {
            LOGGER.log(Level.WARNING, "Leaving the content of a failed transfer in place: " + folder, unreadable);
            primaryFailure.addSuppressed(unreadable);
        }
    }

    private TransferStatus copyPackFolder(String sourceFolder, File destFolder, FsDeviceInfos deviceInfos, boolean isUpload, Runnable beforeEachFile, TransferProgressListener listener) throws IOException {
        // Keep track of transferred bytes and elapsed time
        final long startTime = System.currentTimeMillis();
        AtomicInteger transferred = new AtomicInteger(0);
        int folderSize = (int) FileUtils.getFolderSize(sourceFolder);
        LOGGER.finest("Pack folder size: " + folderSize);

        // Fail for unsupported firmware versions
        if (deviceInfos.getFirmwareMajor() != 2 && deviceInfos.getFirmwareMajor() != 3) {
            throw new StoryTellerException("Failed to copy pack folder: unsupported firmware version " + deviceInfos.getFirmwareMajor());
        }

        for (String required : REQUIRED_FILENAMES) {
            if (!Files.isRegularFile(Paths.get(sourceFolder, required))) {
                throw new StoryTellerException("The pack is incomplete: it has no '" + required + "' file in " + sourceFolder);
            }
        }

        // Assets are cleartext if file '.cleartext' exists
        boolean isCleartext = (new FsStoryPackReader()).isCleartext(Paths.get(sourceFolder), isUpload);
        
        // Always add .cleartext file when downloading
        if (!isUpload) {
            // Indicate that files are cleartext
            new File(destFolder, FsStoryPackReader.CLEARTEXT_FILENAME).createNewFile();
        }

        // Copy folders and files
        // The stream owns an open directory handle per level; when the lambda below throws, the
        // traversal is abandoned mid-way and only try-with-resources still closes them. Leaving them
        // open makes the source pack undeletable on Windows, and on FAT32 its directory entry
        // survives in the parent even after a successful delete.
        try (Stream<Path> sourcePaths = Files.walk(Paths.get(sourceFolder))) {
            sourcePaths.forEach(s -> {
                try {
                    Path d = destFolder.toPath().resolve(Paths.get(sourceFolder).relativize(s));
                    if (Files.isDirectory(s)) {
                        if (!Files.exists(d)) {
                            LOGGER.finer("Creating directory " + d.toString());
                            Files.createDirectory(d);
                        }
                    } else {
                        // DO NOT COPY .cleartext file
                        if (!CipherUtils.shouldBeCopied(s)) {
                            LOGGER.finer("NOT copying file " + s.toString());
                            return;
                        }

                        beforeEachFile.run();
                        int fileSize = (int) FileUtils.getFileSize(s.toAbsolutePath().toString());
                        LOGGER.finer("Copying file " + s.toString() + " to " + d.toString() + " (" + fileSize + " bytes)");

                        if (CipherUtils.shouldBeCiphered(s)) {
                            if (deviceInfos.getFirmwareMajor() == 2) {
                                if (isUpload) {
                                    if (isCleartext) {
                                        byte[] ciphered = CipherUtils.cipherFirstBlockCommonKey(Files.readAllBytes(s));
                                        Files.write(d, ciphered, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
                                    } else {
                                        Files.copy(s, d);
                                    }
                                } else {    // Download
                                    byte[] deciphered = CipherUtils.decipherFirstBlockCommonKey(Files.readAllBytes(s));
                                    Files.write(d, deciphered, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
                                }
                            } else {    // V3
                                if (isUpload) {
                                    byte[] data = Files.readAllBytes(s);
                                    if (!isCleartext) {
                                        data = CipherUtils.decipherFirstBlockCommonKey(data);
                                    }
                                    byte[] ciphered = CipherUtils.cipherFirstBlockSpecificKeyV3(data, deviceInfos.getDeviceKeyV3());
                                    Files.write(d, ciphered, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
                                } else {    // Download
                                    byte[] deciphered = CipherUtils.decipherFirstBlockSpecificKeyV3(Files.readAllBytes(s), deviceInfos.getDeviceKeyV3());
                                    Files.write(d, deciphered, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
                                }
                            }
                        } else {
                            Files.copy(s, d);
                        }

                        // Compute progress and speed
                        int xferred = transferred.addAndGet(fileSize);
                        long elapsed = System.currentTimeMillis() - startTime;
                        double speed = ((double) xferred) / ((double) elapsed / 1000.0);
                        LOGGER.finer("Transferred " + xferred + " bytes in " + elapsed + " ms");
                        LOGGER.finer("Average speed = " + speed + " bytes/sec");
                        TransferStatus status = new TransferStatus(xferred == folderSize, xferred, folderSize, speed);

                        // Call (optional) listener with transfer status
                        if (listener != null) {
                            CompletableFuture.runAsync(() -> listener.onProgress(status));
                            if (status.isDone()) {
                                CompletableFuture.runAsync(() -> listener.onComplete(status));
                            }
                        }
                    }
                } catch (Exception e) {
                    throw new StoryTellerException("Failed to copy pack folder", e);
                }
            });
        }
        beforeEachFile.run();
        // When transfer is complete, generate device-specific boot file
        LOGGER.fine("Generating device-specific boot file");
        try {
            if (deviceInfos.getFirmwareMajor() == 2) {
                CipherUtils.addBootFileV2(destFolder.toPath(), deviceInfos.getUuid());
            } else {
                CipherUtils.addBootFileV3(destFolder.toPath(), deviceInfos.getDeviceKeyV3());
            }
        } catch (IOException e) {
            throw new StoryTellerException("Failed to generate device-specific boot file", e);
        }
        // Before anything refers to this folder: the index is flushed when it is written, and would
        // otherwise reach the card ahead of the content it lists
        beforeEachFile.run();
        flushToDisk(destFolder.toPath());
        return new TransferStatus(transferred.get() == folderSize, transferred.get(), folderSize, 0.0);
    }

    /**
     * Asks the operating system to write out everything under a folder, and the folder's own entry.
     *
     * <p>Like the index writer's, this is a request: what the card's controller does is out of reach.
     */
    private void flushToDisk(Path folder) throws IOException {
        List<Path> paths;
        try (Stream<Path> walk = Files.walk(folder)) {
            paths = walk.collect(Collectors.toList());
        }
        for (Path path : paths) {
            if (!Files.isDirectory(path)) {
                flushFile(path);
            }
        }
        paths.stream().filter(Files::isDirectory).forEach(this::flushDirectory);
        flushDirectory(folder.toAbsolutePath().getParent());
    }

    /** Package-private: a test observes what is flushed, and when. */
    void flushFile(Path file) throws IOException {
        try (FileChannel channel = FileChannel.open(file, StandardOpenOption.WRITE)) {
            channel.force(true);
        }
    }

    private void flushDirectory(Path directory) {
        try (FileChannel channel = FileChannel.open(directory, StandardOpenOption.READ)) {
            channel.force(true);
        } catch (IOException e) {
            // Windows does not open directories, and has no equivalent
            LOGGER.finest("Directory not flushed: " + directory);
        }
    }

    /**
     * The preflight decision, kept apart from the filesystem so it can be exercised directly.
     *
     * <p>Both operands are {@code long} and are compared rather than subtracted: a difference beyond
     * the int range — or beyond the long range — is exactly the case the old {@code int} estimate got
     * wrong, by wrapping negative and passing the check unconditionally.
     */
    static boolean hasEnoughFreeSpace(long freeSpace, long requiredBytes) {
        return freeSpace >= requiredBytes;
    }

    public String computePackFolderName(String uuid) {
        String uuidStr = uuid.replaceAll("-", "");
        return uuidStr.substring(uuidStr.length() - 8).toUpperCase();
    }
}
