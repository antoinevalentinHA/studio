/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package studio.driver.fs;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Keeps a copy, on the computer, of the index about to be replaced.
 *
 * <p>The list of packs exists nowhere but on the card, and a card is what gets corrupted. The copy is
 * the file as it stands, whatever it holds: putting it back is copying it over {@code .pi}.
 *
 * <p>There is one folder per device, named after its metadata file. An index that is already the
 * latest copy is not copied again, and only the last {@link #KEPT} copies of a device are kept.
 *
 * <p>A copy that cannot be made does not prevent the write. It protects against something rare, and
 * a full disk on the computer is no reason to be unable to remove a pack from a device.
 */
class BackedUpPackIndexWriter implements PackIndexWriter {

    private static final Logger LOGGER = Logger.getLogger(BackedUpPackIndexWriter.class.getName());

    static final int KEPT = 50;

    private static final DateTimeFormatter NAME = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS");
    /** Anything else in the folder is not ours to remove. */
    private static final Pattern OWN_FILE = Pattern.compile("\\d{8}-\\d{6}-\\d{3}\\.pi");

    private final PackIndexWriter writer;
    private final Path folder;

    BackedUpPackIndexWriter(PackIndexWriter writer, Path folder) {
        this.writer = writer;
        this.folder = folder;
    }

    @Override
    public void write(String packIndexFilePath, List<UUID> packUUIDs) throws IOException {
        try {
            backUp(Paths.get(packIndexFilePath));
        } catch (IOException | RuntimeException e) {
            LOGGER.log(Level.WARNING, "Failed to keep a copy of the pack index. The index is written all the same.", e);
        }
        writer.write(packIndexFilePath, packUUIDs);
    }

    private void backUp(Path index) throws IOException {
        byte[] current = Files.readAllBytes(index);
        Path deviceFolder = Files.createDirectories(folder.resolve(deviceName(index.resolveSibling(".md"))));
        List<Path> copies = ownFiles(deviceFolder);
        if (!copies.isEmpty() && Arrays.equals(current, Files.readAllBytes(copies.get(copies.size() - 1)))) {
            return;
        }
        // Written under a name that is not one of ours, so that a copy cut short is never the latest
        Path partial = Files.createTempFile(deviceFolder, "copy", ".tmp");
        try {
            Files.write(partial, current);
            Files.move(partial, deviceFolder.resolve(LocalDateTime.now().format(NAME) + ".pi"));
        } finally {
            Files.deleteIfExists(partial);
        }
        for (int i = 0; i < copies.size() + 1 - KEPT; i++) {
            Files.delete(copies.get(i));
        }
    }

    private static List<Path> ownFiles(Path deviceFolder) throws IOException {
        try (Stream<Path> files = Files.list(deviceFolder)) {
            return files.filter(file -> OWN_FILE.matcher(file.getFileName().toString()).matches())
                    .sorted().collect(Collectors.toList());
        }
    }

    /** Tells devices apart without having to understand the metadata, whose layout depends on the model. */
    private static String deviceName(Path metadata) throws IOException {
        if (!Files.isRegularFile(metadata)) {
            return "unknown";
        }
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(metadata));
            StringBuilder name = new StringBuilder();
            for (int i = 0; i < 4; i++) {
                name.append(String.format("%02x", digest[i]));
            }
            return name.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
