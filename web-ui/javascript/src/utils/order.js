/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

/** A copy of the list with one element moved, or in the same order if it cannot go further. */
export function movePack(list, from, offset) {
    const to = from + offset;
    const moved = [...list];
    if (from < 0 || from >= list.length || to < 0 || to >= list.length) {
        return moved;
    }
    moved.splice(to, 0, ...moved.splice(from, 1));
    return moved;
}
