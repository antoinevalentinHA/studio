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
import java.util.List;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Keeps a copy, on the computer, of the index about to be replaced, and of the one replacing it.
 *
 * <p>Both, because they protect from different things. The one before may have been changed by another
 * tool since the last copy; the one after is what the device holds if it is damaged next.
 *
 * <p>A copy that cannot be made does not prevent the write. It protects against something rare, and
 * a full disk on the computer is no reason to be unable to remove a pack from a device.
 */
class BackedUpPackIndexWriter implements PackIndexWriter {

    private static final Logger LOGGER = Logger.getLogger(BackedUpPackIndexWriter.class.getName());

    private final PackIndexWriter writer;
    private final PackIndexBackups backups;

    BackedUpPackIndexWriter(PackIndexWriter writer, PackIndexBackups backups) {
        this.writer = writer;
        this.backups = backups;
    }

    @Override
    public void write(String packIndexFilePath, List<UUID> packUUIDs) throws IOException {
        Path index = Paths.get(packIndexFilePath);
        save(index);
        writer.write(packIndexFilePath, packUUIDs);
        save(index);
    }

    private void save(Path index) {
        try {
            if (Files.exists(index)) {
                backups.save(index);
            }
        } catch (IOException | RuntimeException e) {
            LOGGER.log(Level.WARNING, "Failed to keep a copy of the pack index", e);
        }
    }
}
