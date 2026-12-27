/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package studio.driver.fs;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Detects a device by the partition it mounts, without any access to USB.
 *
 * <p>Devices of the FS kind are used entirely through their partition; USB only ever told when to look
 * for it. This looks regularly instead, for the machines where libusb cannot be used: there is no
 * native library for every platform, and some systems keep USB devices to themselves.
 *
 * <p>It looks at volumes that have nothing to do with a device, a network drive for instance, and any
 * of them can take for ever to answer. Each one is therefore asked with a time limit, and is not asked
 * again until it has answered.
 */
class PartitionWatcher {

    private static final Logger LOGGER = Logger.getLogger(PartitionWatcher.class.getName());

    static final long POLL_DELAY_MS = 3000L;
    private static final long ANSWER_LIMIT_MS = 2000L;
    /** A single look can fail while the card is busy; withdrawing the device then would disturb a transfer. */
    private static final int MISSES_BEFORE_GONE = 2;
    private static final String VOLUME_LIST = "";

    private final Supplier<List<String>> mountPoints;
    private final Function<String, Optional<String>> identify;
    private final Consumer<String> onMounted;
    private final Runnable onGone;
    private final long answerLimitMillis;

    private final ExecutorService probes = Executors.newCachedThreadPool(daemon("partition-probe"));
    private final Map<String, Future<?>> unanswered = new ConcurrentHashMap<>();

    private String current = null;
    private String currentIdentity = null;
    private int misses = 0;

    /**
     * @param identify what distinguishes the device whose partition is a mount point from any other
     *                 device, or nothing when it is not the partition of a device
     * @param onMounted receives the mount point of a device that has just appeared
     */
    PartitionWatcher(Supplier<List<String>> mountPoints, Function<String, Optional<String>> identify,
                     Consumer<String> onMounted, Runnable onGone) {
        this(mountPoints, identify, onMounted, onGone, ANSWER_LIMIT_MS);
    }

    PartitionWatcher(Supplier<List<String>> mountPoints, Function<String, Optional<String>> identify,
                     Consumer<String> onMounted, Runnable onGone, long answerLimitMillis) {
        this.mountPoints = mountPoints;
        this.identify = identify;
        this.onMounted = onMounted;
        this.onGone = onGone;
        this.answerLimitMillis = answerLimitMillis;
    }

    private static ThreadFactory daemon(String name) {
        return task -> {
            Thread thread = new Thread(task, name);
            thread.setDaemon(true);
            return thread;
        };
    }

    void start() {
        Executors.newSingleThreadScheduledExecutor(daemon("partition-watcher"))
                .scheduleWithFixedDelay(this::look, 0, POLL_DELAY_MS, TimeUnit.MILLISECONDS);
    }

    /** One look. Never throws: an exception would silently end the scheduled task. */
    void look() {
        try {
            if (current != null && isStillThere()) {
                return;
            }
            for (String mountPoint : ask(VOLUME_LIST, mountPoints::get).orElse(List.of())) {
                Optional<String> identity = identityOf(mountPoint);
                if (identity.isPresent()) {
                    LOGGER.info("Device partition found on " + mountPoint);
                    current = mountPoint;
                    currentIdentity = identity.get();
                    misses = 0;
                    onMounted.accept(mountPoint);
                    return;
                }
            }
        } catch (RuntimeException e) {
            // The next look will tell
            LOGGER.log(Level.WARNING, "Failed to look for a device partition; will retry", e);
        }
    }

    private boolean isStillThere() {
        Optional<String> identity = identityOf(current);
        if (identity.isPresent() && identity.get().equals(currentIdentity)) {
            misses = 0;
            return true;
        }
        // Another device in the same place is certain, and an absent one is not until it is confirmed
        if (!identity.isPresent() && ++misses < MISSES_BEFORE_GONE) {
            return true;
        }
        LOGGER.info("The device partition is gone from " + current);
        current = null;
        currentIdentity = null;
        onGone.run();
        return false;
    }

    private Optional<String> identityOf(String mountPoint) {
        return ask(mountPoint, () -> identify.apply(mountPoint)).orElse(Optional.empty());
    }

    /** The answer, or nothing when it fails or does not come in time. */
    private <T> Optional<T> ask(String subject, Callable<T> question) {
        Future<?> previous = unanswered.get(subject);
        if (previous != null && !previous.isDone()) {
            return Optional.empty();
        }
        unanswered.remove(subject);
        Future<T> answer = probes.submit(question);
        try {
            return Optional.ofNullable(answer.get(answerLimitMillis, TimeUnit.MILLISECONDS));
        } catch (TimeoutException e) {
            LOGGER.warning("No answer from " + (subject.isEmpty() ? "the list of volumes" : subject)
                    + "; not asking again before it answers");
            unanswered.put(subject, answer);
        } catch (ExecutionException e) {
            // Listing volumes can fail for a moment
            LOGGER.log(Level.FINE, "Failed to look at " + subject, e.getCause());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return Optional.empty();
    }
}
