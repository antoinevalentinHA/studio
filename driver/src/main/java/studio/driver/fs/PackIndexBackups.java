/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package studio.driver.fs;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Copies, on the computer, of the lists of packs of the devices it has written to.
 *
 * <p>The list of packs exists nowhere but on the card, whose content folders carry only the end of a
 * pack's UUID, and a card is what gets corrupted. A copy is the file as it stands, whatever it holds.
 *
 * <p>There is one folder per device, named after its serial number. A list that is already the latest
 * copy is not copied again. Beyond {@link #KEPT} copies the oldest ones go, except the last of each
 * day: moving packs around fifty times in a row must not push out everything older.
 */
class PackIndexBackups {

    private static final Logger LOGGER = Logger.getLogger(PackIndexBackups.class.getName());

    static final int KEPT = 50;
    /** With those of past days included. A copy is 16 bytes per pack. */
    static final int KEPT_AT_MOST = 500;

    private static final int RECORD_SIZE = 16;
    private static final UUID BLANK = new UUID(0, 0);
    private static final DateTimeFormatter NAME = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS");
    /** Anything else in the folder is not ours to remove. */
    private static final Pattern OWN_FILE = Pattern.compile("\\d{8}-\\d{6}-\\d{3}\\.pi");
    private static final int DAY_LENGTH = 8;

    private final Path folder;

    PackIndexBackups(Path folder) {
        this.folder = folder;
    }

    static PackIndexBackups atDefaultLocation() {
        return new PackIndexBackups(Paths.get(System.getProperty("user.home"), ".studio", "backup", "index"));
    }

    void save(Path index) throws IOException {
        byte[] current = Files.readAllBytes(index);
        Path deviceFolder = Files.createDirectories(deviceFolder(index));
        List<Path> copies = ownFiles(deviceFolder);
        if (!copies.isEmpty() && Arrays.equals(current, Files.readAllBytes(copies.get(copies.size() - 1)))) {
            return;
        }
        // Written under a name that is not one of ours, so that a copy cut short is never the latest
        Path partial = Files.createTempFile(deviceFolder, "copy", ".tmp");
        try {
            Files.write(partial, current);
            Path copy = deviceFolder.resolve(nameAfter(copies));
            Files.move(partial, copy);
            copies.add(copy);
        } finally {
            Files.deleteIfExists(partial);
        }
        prune(copies);
    }

    /** The clock can have been set back: the latest copy must sort last all the same. */
    private static String nameAfter(List<Path> copies) {
        LocalDateTime now = LocalDateTime.now();
        if (!copies.isEmpty()) {
            String last = copies.get(copies.size() - 1).getFileName().toString();
            LocalDateTime next = LocalDateTime.parse(last.substring(0, last.length() - ".pi".length()), NAME)
                    .plusNanos(1_000_000);
            now = now.isBefore(next) ? next : now;
        }
        return now.format(NAME) + ".pi";
    }

    private static void prune(List<Path> copies) throws IOException {
        int left = copies.size();
        for (int i = 0; i < copies.size() - 1 && left > KEPT; i++) {
            if (left > KEPT_AT_MOST || day(copies.get(i)).equals(day(copies.get(i + 1)))) {
                Files.delete(copies.get(i));
                left--;
            }
        }
    }

    private static String day(Path copy) {
        return copy.getFileName().toString().substring(0, DAY_LENGTH);
    }

    /** The lists this device has had, the latest first, without those that are empty or damaged. */
    List<List<UUID>> usableLists(Path index) {
        try {
            Path deviceFolder = deviceFolder(index);
            if (!Files.isDirectory(deviceFolder)) {
                return List.of();
            }
            List<Path> copies = ownFiles(deviceFolder);
            Collections.reverse(copies);
            List<List<UUID>> lists = new ArrayList<>();
            for (Path copy : copies) {
                List<UUID> list = usableList(copy);
                if (!list.isEmpty()) {
                    lists.add(list);
                }
            }
            return lists;
        } catch (IOException e) {
            LOGGER.log(Level.WARNING, "Failed to read the copies of the pack index", e);
            return List.of();
        }
    }

    /** What an index file lists, or nothing when it is absent or damaged. */
    static List<UUID> usableList(Path index) throws IOException {
        if (!Files.isRegularFile(index) || Files.size(index) % RECORD_SIZE != 0) {
            return List.of();
        }
        ByteBuffer records = ByteBuffer.wrap(Files.readAllBytes(index));
        List<UUID> list = new ArrayList<>();
        while (records.hasRemaining()) {
            list.add(new UUID(records.getLong(), records.getLong()));
        }
        return list.contains(BLANK) ? List.of() : list;
    }

    private static List<Path> ownFiles(Path deviceFolder) throws IOException {
        try (Stream<Path> files = Files.list(deviceFolder)) {
            return files.filter(file -> OWN_FILE.matcher(file.getFileName().toString()).matches())
                    .sorted().collect(Collectors.toList());
        }
    }

    private Path deviceFolder(Path index) throws IOException {
        return folder.resolve(deviceName(index.resolveSibling(".md")));
    }

    /**
     * Tells devices apart by their serial number, which stays the same when the firmware is updated.
     * Metadata without one, or of an unknown layout, is taken as a whole.
     */
    private static String deviceName(Path metadata) throws IOException {
        if (!Files.isRegularFile(metadata)) {
            return "unknown";
        }
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(identity(Files.readAllBytes(metadata)));
            StringBuilder name = new StringBuilder();
            for (int i = 0; i < 4; i++) {
                name.append(String.format("%02x", digest[i]));
            }
            return name.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] identity(byte[] metadata) {
        int version = metadata.length < 2 ? 0 : (metadata[0] & 0xff) | (metadata[1] & 0xff) << 8;
        byte[] serial = new byte[0];
        if (version >= 1 && version <= 3 && metadata.length >= 18) {
            serial = Arrays.copyOfRange(metadata, 10, 18);
            long number = ByteBuffer.wrap(serial).getLong();
            if (number == 0L || number == -1L || number == -4294967296L) {
                // What the driver knows as "no serial number"
                return metadata;
            }
        } else if (version >= 6 && version <= 7 && metadata.length >= 50) {
            serial = Arrays.copyOfRange(metadata, 26, 50);
        }
        for (byte b : serial) {
            if (b != 0 && b != -1) {
                return serial;
            }
        }
        return metadata;
    }
}
