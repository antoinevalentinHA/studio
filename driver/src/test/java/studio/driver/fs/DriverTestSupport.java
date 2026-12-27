/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package studio.driver.fs;

import org.objenesis.Objenesis;
import org.objenesis.ObjenesisStd;
import org.usb4java.Device;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.Path;

/**
 * Test-only helpers to exercise {@link FsStoryTellerAsyncDriver} against a plain directory.
 *
 * <p>Why this exists: the driver's only constructor calls
 * {@code LibUsbDetectionHelper.initializeLibUsb(...)}, which initialises a native libusb context,
 * starts a worker thread and registers a JVM shutdown hook. None of that is available or desirable
 * in a unit test, and none of it is needed by the methods characterised here — they read
 * {@code partitionMountPoint} and nothing else. We therefore allocate the instance without running
 * its constructor and set the one field that matters.
 *
 * <p>This is a deliberate consequence of the driver having no seam between USB detection and
 * filesystem access. The intent is <em>not</em> to make this permanent: a future refactor extracting
 * a partition abstraction taking a {@link Path} would let these tests drop the reflection entirely.
 * Until then, reflection is the only way to characterise the existing behaviour without changing it.
 */
final class DriverTestSupport {

    private static final Objenesis OBJENESIS = new ObjenesisStd();

    private DriverTestSupport() {
    }

    /** A driver instance whose {@code partitionMountPoint} points at {@code partitionRoot}. */
    static FsStoryTellerAsyncDriver driverMountedOn(Path partitionRoot) {
        return driverMountedOn(partitionRoot, new TemporaryFilePackIndexWriter());
    }

    /**
     * Same, with a chosen {@link PackIndexWriter}.
     *
     * <p>Objenesis skips the constructors, so collaborators the driver would normally receive there
     * have to be set by hand. The default is the real writer, which is what keeps every test written
     * before the seam existed observing the same filesystem behaviour it always did.
     */
    static FsStoryTellerAsyncDriver driverMountedOn(Path partitionRoot, PackIndexWriter packIndexWriter) {
        return driverMountedOn(FsStoryTellerAsyncDriver.class, partitionRoot, packIndexWriter);
    }

    private static <T extends FsStoryTellerAsyncDriver> T driverMountedOn(Class<T> type, Path partitionRoot, PackIndexWriter packIndexWriter) {
        T driver = OBJENESIS.newInstance(type);
        setDriverField(driver, "partitionMountPoint", partitionRoot.toString());
        setDriverField(driver, "packIndexWriter", packIndexWriter);
        setDriverField(driver, "packIndexBackups", new PackIndexBackups(backupsOf(partitionRoot)));
        return driver;
    }

    /**
     * Same as {@link #driverMountedOn(Path)} plus a non-null {@code device}, which several public
     * methods require as a "device is plugged" precondition. The Device instance is inert: usb4java's
     * Device holds a single {@code long} pointer, declares no finaliser, and is only ever null-checked
     * by the code under test.
     */
    static FsStoryTellerAsyncDriver pluggedDriverMountedOn(Path partitionRoot) {
        return pluggedDriverMountedOn(partitionRoot, new TemporaryFilePackIndexWriter());
    }

    /** Same, with a chosen {@link PackIndexWriter}. */
    static FsStoryTellerAsyncDriver pluggedDriverMountedOn(Path partitionRoot, PackIndexWriter packIndexWriter) {
        return pluggedDriverMountedOn(FsStoryTellerAsyncDriver.class, partitionRoot, packIndexWriter);
    }

    /** Same, for a subclass that overrides one step. Its own fields are not initialised either. */
    static <T extends FsStoryTellerAsyncDriver> T pluggedDriverMountedOn(Class<T> type, Path partitionRoot, PackIndexWriter packIndexWriter) {
        T driver = driverMountedOn(type, partitionRoot, packIndexWriter);
        setDriverField(driver, "device", newInertDevice(1));
        setDriverField(driver, "listeners", new java.util.ArrayList<>());
        return driver;
    }

    /** Where a driver under test looks for copies. Nothing is there unless the test puts it. */
    static Path backupsOf(Path partitionRoot) {
        return partitionRoot.resolveSibling(partitionRoot.getFileName() + "-backups");
    }

    /** Two of them are equal when their pointers are, as for real ones. */
    static Device newInertDevice(long pointer) {
        try {
            Constructor<Device> ctor = Device.class.getDeclaredConstructor();
            ctor.setAccessible(true);
            Device device = ctor.newInstance();
            setField(device, "devicePointer", pointer);
            return device;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Cannot build an inert usb4java Device", e);
        }
    }

    static void setField(Object target, String name, Object value) {
        setField(target.getClass(), target, name, value);
    }

    private static void setDriverField(FsStoryTellerAsyncDriver driver, String name, Object value) {
        setField(FsStoryTellerAsyncDriver.class, driver, name, value);
    }

    private static void setField(Class<?> type, Object target, String name, Object value) {
        try {
            Field field = type.getDeclaredField(name);
            field.setAccessible(true);
            field.set(target, value);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Cannot set field " + name, e);
        }
    }

    /** Invokes a private no-arg method and unwraps the underlying failure, if any. */
    static Object invokePrivate(Object target, String name) throws Throwable {
        Method method = target.getClass().getDeclaredMethod(name);
        method.setAccessible(true);
        try {
            return method.invoke(target);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }

    /** Root cause of a failed CompletableFuture / wrapped reflective call. */
    static Throwable rootCause(Throwable t) {
        Throwable current = t;
        while (current.getCause() != null && current.getCause() != current) {
            current = current.getCause();
        }
        return current;
    }
}
