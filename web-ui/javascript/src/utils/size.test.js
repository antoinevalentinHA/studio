/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

import {formatSize} from './size';

it('uses the unit that fits', () => {
    expect(formatSize(0, 'en')).toBe('0 B');
    expect(formatSize(1023, 'en')).toBe('1,023 B');
    expect(formatSize(1536, 'en')).toBe('1.5 kB');
    expect(formatSize(45 * 1024 * 1024, 'en')).toBe('45 MB');
    expect(formatSize(3000 * 1024 * 1024 * 1024, 'en')).toBe('3,000 GB');
});

it('names units in the language of the page', () => {
    expect(formatSize(2 * 1024 * 1024, 'fr-FR')).toBe('2 Mo');
    expect(formatSize(12, undefined)).toBe('12 B');
});
