/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

import {isNewerRelease} from './release';

const infos = {version: '0.4.3-fork.2', timestamp: '2026-09-06T09:20:00Z'};
const release = (tag_name, published_at) => ({tag_name, name: 'STUdio ' + tag_name, published_at});

test('a release published after this build is announced', () => {
    expect(isNewerRelease(release('0.4.3-fork.3', '2026-12-30T10:00:00Z'), infos)).toBe(true);
});

test('the release of this very build is not, although it was published after it', () => {
    expect(isNewerRelease(release('0.4.3-fork.2', '2026-09-06T09:24:30Z'), infos)).toBe(false);
});

test('neither is an older release, nor the absence of any', () => {
    expect(isNewerRelease(release('0.4.3-fork.1', '2026-08-21T06:49:57Z'), infos)).toBe(false);
    expect(isNewerRelease({}, infos)).toBe(false);
});
