/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package studio.webui;

import java.net.URI;

/** Why this instance does not start: another one already serves the application. */
class AlreadyRunningException extends RuntimeException {

    AlreadyRunningException(URI address) {
        super("STUdio is already running on " + address);
    }
}
