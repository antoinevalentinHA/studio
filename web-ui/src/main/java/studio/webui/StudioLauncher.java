/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package studio.webui;

import io.vertx.core.DeploymentOptions;
import io.vertx.core.Launcher;
import io.vertx.core.Vertx;

/**
 * The entry point of the application, whichever way it is started.
 *
 * <p>Two things the stock Vert.x launcher does not do. It prepares {@link UserFolder the user's
 * folder}, which only the shell scripts used to do — in two languages — so that nothing but those
 * scripts could start the application. And it ends the process with a non-zero status when the
 * application could not start: Vert.x 3.9 exits with 0, which tells a launcher script, a service
 * manager or a test that all went well.
 */
public class StudioLauncher extends Launcher {

    static final int EXIT_START_FAILED = 1;
    /** Not a failure for whoever double-clicked: the page of the running one has been opened. */
    static final int EXIT_ALREADY_RUNNING = 3;

    public static void main(String[] args) {
        new StudioLauncher().dispatch(args.length > 0 ? args
                : new String[]{"run", MainVerticle.class.getName()});
    }

    @Override
    public void afterStartingVertx(Vertx vertx) {
        UserFolder.atDefaultLocation().prepare(UserFolder.bundledAgentFolder());
    }

    @Override
    public void handleDeployFailed(Vertx vertx, String mainVerticle, DeploymentOptions deploymentOptions,
                                   Throwable cause) {
        // The runner prints the cause itself, so it is not repeated here.
        vertx.close(closed -> System.exit(
                cause instanceof AlreadyRunningException ? EXIT_ALREADY_RUNNING : EXIT_START_FAILED));
    }
}
