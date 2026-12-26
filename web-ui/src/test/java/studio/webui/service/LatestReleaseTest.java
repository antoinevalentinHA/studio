/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package studio.webui.service;

import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which release a user is told about. <strong>Specifications.</strong> */
class LatestReleaseTest {

    private static JsonObject release(String name, String date, boolean prerelease, boolean draft) {
        return new JsonObject().put("name", name).put("published_at", date)
                .put("prerelease", prerelease).put("draft", draft);
    }

    private static String latest(JsonObject... releases) {
        JsonArray list = new JsonArray();
        for (JsonObject release : releases) {
            list.add(release);
        }
        return EvergreenService.latestOf(list).getString("name");
    }

    @Test
    @DisplayName("while there are only pre-releases, the most recent one")
    void onlyPreReleases() {
        assertEquals("fork.2", latest(
                release("fork.1", "2026-08-21T06:48:46Z", true, false),
                release("fork.2", "2026-09-06T09:23:58Z", true, false)));
    }

    @Test
    @DisplayName("a stable release, even older than a pre-release")
    void stableFirst() {
        assertEquals("1.0", latest(
                release("1.1-beta", "2027-02-01T00:00:00Z", true, false),
                release("1.0", "2027-01-01T00:00:00Z", false, false),
                release("0.9", "2026-12-01T00:00:00Z", false, false)));
    }

    @Test
    @DisplayName("never a draft, and nothing when there is nothing")
    void draftsAndNothing() {
        assertTrue(EvergreenService.latestOf(new JsonArray()
                .add(release("draft", null, false, true))).isEmpty());
        assertTrue(EvergreenService.latestOf(new JsonArray()).isEmpty());
    }
}
