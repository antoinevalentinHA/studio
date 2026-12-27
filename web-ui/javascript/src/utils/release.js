/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

/**
 * Whether a GitHub release is worth telling the user about.
 *
 * The tag is the version; the name is free text. The dates alone would not do: a release is always
 * published after its own build.
 */
export function isNewerRelease(release, infos) {
    return !!release.tag_name
        && release.tag_name !== infos.version
        && Date.parse(release.published_at) > Date.parse(infos.timestamp);
}
