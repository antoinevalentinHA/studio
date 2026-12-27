/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package studio.webui;

import io.vertx.core.logging.Logger;
import io.vertx.core.logging.LoggerFactory;

import java.awt.AWTError;
import java.awt.Desktop;
import java.net.URI;
import java.util.List;

/**
 * Opens the web UI in the user's browser, by whichever means this desktop offers.
 *
 * <p>{@code Desktop.isDesktopSupported()} is not enough to call {@code browse}: on KDE and several
 * other Linux desktops the class is supported and the BROWSE action is not, which raised an
 * exception and left the user with a log full of Java and no page. {@code xdg-open} is what those
 * desktops do provide.
 *
 * <p>Whatever happens, the address is written to the log: it is the one thing a user needs when
 * nothing opened by itself.
 */
class BrowserOpener {

    private static final Logger LOGGER = LoggerFactory.getLogger(BrowserOpener.class);

    /** One way of opening an address. Throws, or returns false, when it is not available. */
    interface Method {
        boolean open(URI uri) throws Exception;
    }

    private final List<Method> methods;

    BrowserOpener() {
        this(List.of(BrowserOpener::withDesktop, BrowserOpener::withXdgOpen));
    }

    BrowserOpener(List<Method> methods) {
        this.methods = methods;
    }

    /** @return whether something accepted to open the address. */
    boolean open(URI uri) {
        for (Method method : methods) {
            try {
                if (method.open(uri)) {
                    return true;
                }
            } catch (Exception | LinkageError | AWTError e) {
                // The errors are what a runtime without its graphical part, or a stale DISPLAY, raises
                LOGGER.debug("Could not open the browser this way, trying the next one", e);
            }
        }
        LOGGER.warn("No browser could be opened automatically. Open " + uri + " to use STUdio.");
        return false;
    }

    private static boolean withDesktop(URI uri) throws Exception {
        if (!Desktop.isDesktopSupported() || !Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
            return false;
        }
        Desktop.getDesktop().browse(uri);
        return true;
    }

    private static boolean withXdgOpen(URI uri) throws Exception {
        if (!System.getProperty("os.name", "").toLowerCase().contains("linux")) {
            return false;
        }
        new ProcessBuilder("xdg-open", uri.toString())
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start();
        return true;
    }
}
