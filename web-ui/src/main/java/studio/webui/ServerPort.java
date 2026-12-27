/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package studio.webui;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ServerSocket;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Which port the application listens on, and who already holds it.
 *
 * <p>The port is a setting; the address is not. {@link MainVerticle#listenHost()} explains why the
 * address stays on the loopback: that rule is about who can reach the application, and the port has
 * no bearing on it.
 */
final class ServerPort {

    /** Overrides the port. Named after the other settings read from system properties. */
    static final String PORT_PROP = "studio.port";

    private static final int PROBE_TIMEOUT_MS = 2000;
    private static final int PROBE_MAX_BYTES = 4096;

    /** What stands on the port before the application tries to take it. */
    enum Occupant {
        /** The port can be bound. */
        NONE,
        /** Another STUdio answers there. */
        STUDIO,
        /** Something else holds it. */
        OTHER
    }

    private ServerPort() {
    }

    /**
     * The configured port, or {@code defaultPort} when none is.
     *
     * @throws IllegalArgumentException when the setting is not a usable port. Falling back to the
     *                                  default would start the application somewhere the user has
     *                                  explicitly asked it not to be.
     */
    static int configured(int defaultPort) {
        String value = System.getProperty(PORT_PROP);
        if (value == null || value.trim().isEmpty()) {
            return defaultPort;
        }
        try {
            int port = Integer.parseInt(value.trim());
            if (port >= 1 && port <= 65535) {
                return port;
            }
        } catch (NumberFormatException e) {
            // Reported below, with the same message as an out-of-range number.
        }
        throw new IllegalArgumentException("Invalid " + PORT_PROP + ": `" + value + "` is not a port number (1-65535)");
    }

    static Occupant occupantOf(String host, int port) {
        try (ServerSocket probe = new ServerSocket()) {
            // Same option the server itself uses on POSIX; without it, connections left in TIME_WAIT by an instance
            // that has just been closed would read as an occupied port. On Windows the option means
            // something else — it lets two processes share a port — so it stays off there.
            probe.setReuseAddress(!System.getProperty("os.name", "").toLowerCase().contains("win"));
            probe.bind(new InetSocketAddress(host, port));
            return Occupant.NONE;
        } catch (IOException inUse) {
            return answersLikeStudio(host, port) ? Occupant.STUDIO : Occupant.OTHER;
        }
    }

    /** STUdio is the application whose version endpoint answers with a version and a build timestamp. */
    private static boolean answersLikeStudio(String host, int port) {
        HttpURLConnection connection = null;
        try {
            URL url = new URL("http", host, port, "/api/evergreen/infos");
            // Never through a proxy: the question is about this machine.
            connection = (HttpURLConnection) url.openConnection(Proxy.NO_PROXY);
            connection.setConnectTimeout(PROBE_TIMEOUT_MS);
            connection.setReadTimeout(PROBE_TIMEOUT_MS);
            connection.setInstanceFollowRedirects(false);
            if (connection.getResponseCode() != 200) {
                return false;
            }
            try (InputStream body = connection.getInputStream()) {
                String text = new String(body.readNBytes(PROBE_MAX_BYTES), StandardCharsets.UTF_8);
                return text.contains("\"version\"") && text.contains("\"timestamp\"");
            }
        } catch (IOException notHttpOrNotAnswering) {
            return false;
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }
}
