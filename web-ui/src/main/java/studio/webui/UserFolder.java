/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package studio.webui;

import io.vertx.core.logging.Logger;
import io.vertx.core.logging.LoggerFactory;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.CodeSource;
import java.util.Optional;

/** The per-user {@code .studio} folder: its layout, and the two JARs the Luniistore agent is loaded from. */
final class UserFolder {

    private static final Logger LOGGER = LoggerFactory.getLogger(UserFolder.class);

    private static final String[] FOLDERS = {"agent", "db", "library"};

    private final Path root;

    UserFolder(Path root) {
        this.root = root;
    }

    static UserFolder atDefaultLocation() {
        return new UserFolder(Paths.get(System.getProperty("user.home"), ".studio"));
    }

    /** The {@code agent} folder of the distribution, next to the application's JAR. Absent in a checkout. */
    static Optional<Path> bundledAgentFolder() {
        try {
            CodeSource source = UserFolder.class.getProtectionDomain().getCodeSource();
            if (source == null) {
                return Optional.empty();
            }
            Path folder = Paths.get(source.getLocation().toURI()).resolveSibling("agent");
            return Files.isDirectory(folder) ? Optional.of(folder) : Optional.empty();
        } catch (URISyntaxException | RuntimeException e) {
            LOGGER.warn("Could not locate the bundled agent", e);
            return Optional.empty();
        }
    }

    /**
     * Creates what is missing and installs the agent. Nothing already there is removed.
     *
     * <p>A failure is logged and not raised. The agent is a convenience the application does without
     * — and its JAR is locked on Windows while the Luniistore runs with it — and a folder that cannot
     * be created is reported, with its own message, by the service that needs it.
     */
    void prepare(Optional<Path> bundledAgent) {
        for (String folder : FOLDERS) {
            try {
                Files.createDirectories(root.resolve(folder));
            } catch (IOException e) {
                LOGGER.error("Failed to create " + root.resolve(folder), e);
            }
        }
        bundledAgent.ifPresent(source -> {
            install(source, "studio-agent-", "studio-agent.jar");
            install(source, "studio-metadata-", "studio-metadata.jar");
        });
    }

    private void install(Path source, String prefix, String installedName) {
        Path installed = root.resolve("agent").resolve(installedName);
        try (DirectoryStream<Path> jars = Files.newDirectoryStream(source, prefix + "*.jar")) {
            for (Path jar : jars) {
                Files.copy(jar, installed, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            LOGGER.warn("Could not install " + installed + ". It is only needed by the Luniistore agent.", e);
        }
    }
}
