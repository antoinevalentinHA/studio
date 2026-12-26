/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package studio.webui;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("Opening the browser")
class BrowserOpenerTest {

    private static final URI ADDRESS = URI.create("http://localhost:8080");

    private final List<String> asked = new ArrayList<>();

    private BrowserOpener.Method method(String name, boolean accepts) {
        return uri -> {
            asked.add(name);
            return accepts;
        };
    }

    @Test
    @DisplayName("the first method that works is the only one used")
    void stopsAtTheFirstSuccess() {
        assertTrue(new BrowserOpener(List.of(method("a", true), method("b", true))).open(ADDRESS));
        assertEquals(List.of("a"), asked);
    }

    @Test
    @DisplayName("a method that throws, as Desktop.browse does on KDE, gives way to the next one")
    void fallsBackWhenAMethodThrows() {
        BrowserOpener.Method unsupported = uri -> {
            throw new UnsupportedOperationException("The BROWSE action is not supported on the current platform!");
        };
        assertTrue(new BrowserOpener(List.of(unsupported, method("b", true))).open(ADDRESS));
        assertEquals(List.of("b"), asked);
    }

    @Test
    @DisplayName("nothing working is reported, not thrown")
    void reportsWhenNothingWorks() {
        assertFalse(new BrowserOpener(List.of(method("a", false))).open(ADDRESS));
    }
}
