/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package studio.webui.service;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Specifications: saving a pack over an earlier version, which is what the editor does. */
class LibraryReplacementTest {

    private static final byte[] BEFORE = "evenings of work".getBytes();

    @TempDir
    Path root;

    private Path library;
    private String previous;
    private LibraryService service;

    @BeforeEach
    void setUp() throws IOException {
        library = Files.createDirectories(root.resolve("library"));
        previous = System.getProperty(LibraryService.LOCAL_LIBRARY_PROP);
        System.setProperty(LibraryService.LOCAL_LIBRARY_PROP, library + File.separator);
        service = new LibraryService(null);
        Files.write(library.resolve("mine.zip"), BEFORE);
    }

    @AfterEach
    void tearDown() {
        if (previous == null) {
            System.clearProperty(LibraryService.LOCAL_LIBRARY_PROP);
        } else {
            System.setProperty(LibraryService.LOCAL_LIBRARY_PROP, previous);
        }
    }

    private List<String> entries() throws IOException {
        try (Stream<Path> files = Files.list(library)) {
            return files.map(file -> file.getFileName().toString()).sorted().collect(Collectors.toList());
        }
    }

    @Test
    @DisplayName("the new version takes the place of the old one")
    void replaced() throws IOException {
        Path uploaded = Files.write(root.resolve("upload"), "new".getBytes());

        assertTrue(service.addPackFile("mine.zip", uploaded.toString()));

        assertArrayEquals("new".getBytes(), Files.readAllBytes(library.resolve("mine.zip")));
        assertEquals(List.of("mine.zip"), entries());
        assertFalse(Files.exists(uploaded));
    }

    @Test
    @DisplayName("a replacement that fails leaves the version that was there")
    void failedReplacement() throws IOException {
        assertThrows(RuntimeException.class,
                () -> service.addPackFile("mine.zip", root.resolve("not-there").toString()));

        assertArrayEquals(BEFORE, Files.readAllBytes(library.resolve("mine.zip")));
        assertEquals(List.of("mine.zip"), entries());
    }

    @Test
    @DisplayName("a pack that is a folder is not replaced by a file")
    void folder() throws IOException {
        Path folder = Files.createDirectories(library.resolve("folder.zip"));
        Path uploaded = Files.write(root.resolve("upload"), "new".getBytes());

        assertFalse(service.addPackFile("folder.zip", uploaded.toString()));

        assertTrue(Files.isDirectory(folder));
        assertTrue(Files.exists(uploaded));
    }
}
