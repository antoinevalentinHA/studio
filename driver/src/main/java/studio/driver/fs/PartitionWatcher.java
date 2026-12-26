/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package studio.driver.fs;

import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Detects a device by the partition it mounts, without any access to USB.
 *
 * <p>Devices of the FS kind are used entirely through their partition; USB only ever told when to look
 * for it. This looks regularly instead, for the machines where libusb cannot be used: there is no
 * native library for every platform, and some systems keep USB devices to themselves.
 */
class PartitionWatcher {

    private static final Logger LOGGER = Logger.getLogger(PartitionWatcher.class.getName());

    static final long POLL_DELAY_MS = 3000L;

    private final Supplier<List<String>> mountPoints;
    private final Predicate<String> isDevice;
    private final Consumer<String> onMounted;
    private final Runnable onGone;

    private String current = null;

    /**
     * @param isDevice whether a mount point is the partition of a device
     * @param onMounted receives the mount point of a device that has just appeared
     */
    PartitionWatcher(Supplier<List<String>> mountPoints, Predicate<String> isDevice,
                     Consumer<String> onMounted, Runnable onGone) {
        this.mountPoints = mountPoints;
        this.isDevice = isDevice;
        this.onMounted = onMounted;
        this.onGone = onGone;
    }

    void start() {
        Executors.newSingleThreadScheduledExecutor(task -> {
            Thread thread = new Thread(task, "partition-watcher");
            thread.setDaemon(true);
            return thread;
        }).scheduleWithFixedDelay(this::look, 0, POLL_DELAY_MS, TimeUnit.MILLISECONDS);
    }

    /** One look. Never throws: an exception would silently end the scheduled task. */
    void look() {
        try {
            if (current != null) {
                if (isDevice.test(current)) {
                    return;
                }
                LOGGER.info("The device partition is gone from " + current);
                current = null;
                onGone.run();
            }
            for (String mountPoint : mountPoints.get()) {
                if (isDevice.test(mountPoint)) {
                    LOGGER.info("Device partition found on " + mountPoint);
                    current = mountPoint;
                    onMounted.accept(mountPoint);
                    return;
                }
            }
        } catch (RuntimeException e) {
            // Listing volumes can fail for a moment. The next look will tell.
            LOGGER.log(Level.WARNING, "Failed to look for a device partition; will retry", e);
        }
    }
}
