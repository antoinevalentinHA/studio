/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package studio.webui.service;

import io.vertx.config.ConfigRetriever;
import io.vertx.config.ConfigRetrieverOptions;
import io.vertx.config.ConfigStoreOptions;
import io.vertx.core.Future;
import io.vertx.core.Vertx;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.json.DecodeException;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import io.vertx.core.logging.Logger;
import io.vertx.core.logging.LoggerFactory;
import io.vertx.ext.web.client.HttpResponse;
import io.vertx.ext.web.client.WebClient;

import java.util.Comparator;

public class EvergreenService {

    public static final String GITHUB_API_FQDN = "api.github.com";
    public static final String GITHUB_RAW_FQDN = "raw.githubusercontent.com";
    public static final String GITHUB_API_ROOT = "/repos/antoinevalentinHA/studio";
    // All of them, not /releases/latest: that one ignores pre-releases. See latestOf
    public static final String GITHUB_API_LATEST_RELEASE = GITHUB_API_ROOT + "/releases";
    public static final String GITHUB_API_ANNOUNCE_COMMIT = GITHUB_API_ROOT + "/commits?path=ANNOUNCE.md";
    public static final String GITHUB_API_ANNOUNCE_CONTENT = "/antoinevalentinHA/studio/master/ANNOUNCE.md";

    public static final String GITHUB_API_BUILTIN_ANNOUNCE_CONTENT_EN = "### Good news, everyone!\n\nSTUdio is improving, at a slow but steady pace, and that's primarily thanks to your feedback. Thanks for letting me know what's missing or broken (and also what's not \uD83D\uDE01)!\n\nTo better benefit from this feedback, I wanted a way to communicate directly to you and let you know how STUdio is evolving. So here it is: **a brand new announce mechanism!**\n\nI plan to use it sparsely, to announce major features and occasionally request your feedback (a beta version will be released soon). These announces **are only displayed once**, and **you can opt-out if you feel like it**.\n\nHere's to all the great story packs you're building! \uD83C\uDF7B";
    public static final String GITHUB_API_BUILTIN_ANNOUNCE_CONTENT_FR = "### Good news, everyone!\n\nSTUdio s'améliore, lentement mais sûrement, et le mérite en revient grandement à tous vos retours. Merci de me faire savoir ce qu'il manque ou ce qui est cassé (et aussi ce qui ne l'est pas \uD83D\uDE01) !\n\nPour tirer avantage au mieux de vos retours, je souhaitais pouvoir communiquer directement avec vous pour vous faire part des évolutions de STUdio. Alors le voici : **le tout nouveau mécanisme d'annonces !**\n\nJe prévois de l'utiliser avec parcimonie, pour annoncer les fonctionnalités majeures et faire appel à vous occasionnellement (une version bêta va bientôt voir le jour). Ces annonces **ne s'afficheront qu'une fois**, et **vous pouvez les désactiver si vous le souhaitez**.\n\nÀ tous les packs d'histoires que vous créerez ! \uD83C\uDF7B";

    /**
     * How long a single GitHub request may take before it is failed. Without a bound, an unreachable or
     * stalling GitHub (firewalled network, captive portal) leaves the future pending forever and the
     * frontend stuck on its "fetching" toast. Five seconds is well above a normal round trip to GitHub
     * and well below what a user would wait at startup.
     */
    public static final long HTTP_TIMEOUT_MS = 5_000;

    private final Logger LOGGER = LoggerFactory.getLogger(EvergreenService.class);

    private ConfigRetriever configRetriever;
    private WebClient webClient;
    private final String apiHost;
    private final String rawHost;
    private final int port;
    private final boolean ssl;
    private final long timeoutMs;

    public EvergreenService(Vertx vertx) {
        this(vertx, GITHUB_API_FQDN, GITHUB_RAW_FQDN, 443, true, HTTP_TIMEOUT_MS);
    }

    /**
     * Seam for tests: where the GitHub API and raw content are reached, and how long to wait for them.
     * Production always goes through {@link #EvergreenService(Vertx)}.
     */
    EvergreenService(Vertx vertx, String apiHost, String rawHost, int port, boolean ssl, long timeoutMs) {
        ConfigStoreOptions propertiesStore = new ConfigStoreOptions()
                .setType("file")
                .setFormat("properties")
                .setConfig(new JsonObject().put("path", "evergreen.properties"));
        ConfigRetrieverOptions options = new ConfigRetrieverOptions().addStore(propertiesStore);
        configRetriever = ConfigRetriever.create(vertx, options);
        webClient = WebClient.create(vertx);
        this.apiHost = apiHost;
        this.rawHost = rawHost;
        this.port = port;
        this.ssl = ssl;
        this.timeoutMs = timeoutMs;
    }

    public Future<JsonObject> infos() {
        Future<JsonObject> future = Future.future();
        configRetriever.getConfig(ar -> {
            if (ar.succeeded()) {
                future.tryComplete(ar.result());
            } else {
                future.tryFail(ar.cause());
            }
        });
        return future;
    }

    public Future<JsonObject> latest() {
        // Latest available release (from github)
        Future<JsonObject> future = Future.future();
        webClient
                .get(port, apiHost, GITHUB_API_LATEST_RELEASE)
                .ssl(ssl)
                .timeout(timeoutMs)
                .send(ar -> {
                    if (ar.succeeded()) {
                        JsonArray releases = jsonArrayOrNull(ar.result());
                        if (releases == null) {
                            future.tryFail(unexpectedAnswer(ar.result()));
                        } else {
                            future.tryComplete(latestOf(releases));
                        }
                    } else {
                        future.tryFail(ar.cause());
                    }
                });
        return future;
    }

    public Future<JsonObject> announce() {
        Future<JsonObject> future = Future.future();
        // Get announce's last modification date (from github)
        webClient
                .get(port, apiHost, GITHUB_API_ANNOUNCE_COMMIT)
                .ssl(ssl)
                .timeout(timeoutMs)
                .send(ar -> {
                    if (ar.succeeded()) {
                        JsonArray commits = jsonArrayOrNull(ar.result());
                        if (commits == null) {
                            future.tryFail(unexpectedAnswer(ar.result()));
                            return;
                        }
                        if (commits.size() == 0) {
                             // First announce
                            future.tryComplete(new JsonObject()
                                    .put("date", "2020-05-12T00:00:00.000Z")
                                    .put("content", GITHUB_API_BUILTIN_ANNOUNCE_CONTENT_EN + "\n\n-----\n\n" + GITHUB_API_BUILTIN_ANNOUNCE_CONTENT_FR)
                            );
                        } else {
                            String commitDate = commits.getJsonObject(0).getJsonObject("commit").getJsonObject("committer").getString("date");
                            // Get announce content (from github)
                            webClient
                                    .get(port, rawHost, GITHUB_API_ANNOUNCE_CONTENT)
                                    .ssl(ssl)
                                    .timeout(timeoutMs)
                                    .send(ar2 -> {
                                        if (ar2.succeeded() && ar2.result().statusCode() != 200) {
                                            future.tryFail(unexpectedAnswer(ar2.result()));
                                        } else if (ar2.succeeded()) {
                                            String content = ar2.result().bodyAsString();
                                            future.tryComplete(new JsonObject().put("date", commitDate).put("content", content));
                                        } else {
                                            future.tryFail(ar2.cause());
                                        }
                                    });
                        }
                    } else {
                        future.tryFail(ar.cause());
                    }
                });
        return future;
    }

    /**
     * The release to compare the running version with: the most recent stable one, or the most recent
     * pre-release as long as nothing else was published, which GitHub's own "latest" does not cover.
     * An empty object when there is none.
     */
    static JsonObject latestOf(JsonArray releases) {
        return releases.stream()
                .map(JsonObject.class::cast)
                .filter(release -> !release.getBoolean("draft", false))
                // Stable first, then the most recent: dates are ISO-8601 in UTC, and sort as text
                .min(Comparator.comparing((JsonObject release) -> release.getBoolean("prerelease", false))
                        .thenComparing(release -> release.getString("published_at", ""), Comparator.reverseOrder()))
                .orElseGet(JsonObject::new);
    }

    /** GitHub answers errors, such as a reached rate limit, with an object where a list is expected. */
    private static JsonArray jsonArrayOrNull(HttpResponse<Buffer> response) {
        try {
            return response.statusCode() == 200 ? response.bodyAsJsonArray() : null;
        } catch (DecodeException e) {
            return null;
        }
    }

    private static Throwable unexpectedAnswer(HttpResponse<Buffer> response) {
        return new IllegalStateException("Unexpected answer from GitHub: status " + response.statusCode());
    }

}
