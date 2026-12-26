/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package studio.webui;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("The per-user folder")
class UserFolderTest {

    @TempDir
    Path home;

    @Test
    @DisplayName("is created with the folders the services expect")
    void createsFolders() {
        Path root = home.resolve("with spaces").resolve(".studio");
        new UserFolder(root).prepare(Optional.empty());
        for (String folder : new String[]{"agent", "db", "library"}) {
            assertTrue(Files.isDirectory(root.resolve(folder)), folder);
        }
    }

    @Test
    @DisplayName("receives the bundled agent under a name without version, replacing an older one")
    void installsAgent() throws Exception {
        Path bundled = Files.createDirectories(home.resolve("dist/agent"));
        Files.writeString(bundled.resolve("studio-agent-9.9-jar-with-dependencies.jar"), "new agent");
        Files.writeString(bundled.resolve("studio-metadata-9.9-jar-with-dependencies.jar"), "new metadata");
        Path root = home.resolve(".studio");
        Files.createDirectories(root.resolve("agent"));
        Files.writeString(root.resolve("agent/studio-agent.jar"), "old agent");

        new UserFolder(root).prepare(Optional.of(bundled));

        assertEquals("new agent", Files.readString(root.resolve("agent/studio-agent.jar")));
        assertEquals("new metadata", Files.readString(root.resolve("agent/studio-metadata.jar")));
    }

    @Test
    @DisplayName("keeps what is already in it")
    void keepsContent() throws Exception {
        Path pack = home.resolve(".studio/library/pack.zip");
        Files.createDirectories(pack.getParent());
        Files.writeString(pack, "a story");
        new UserFolder(home.resolve(".studio")).prepare(Optional.empty());
        assertEquals("a story", Files.readString(pack));
    }

    @Test
    @DisplayName("an agent that cannot be installed does not prevent the application from starting")
    void agentFailureIsNotFatal() {
        assertDoesNotThrow(() -> new UserFolder(home.resolve(".studio")).prepare(Optional.of(home.resolve("absent"))));
    }
}
