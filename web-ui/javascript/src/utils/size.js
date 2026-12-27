/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

const UNITS = {
    en: ['B', 'kB', 'MB', 'GB'],
    fr: ['o', 'ko', 'Mo', 'Go']
};

/** A size a person can read, in the units and with the decimal separator of their language. */
export function formatSize(bytes, language) {
    const units = (language || '').startsWith('fr') ? UNITS.fr : UNITS.en;
    let value = bytes;
    let unit = 0;
    while (value >= 1024 && unit < units.length - 1) {
        value /= 1024;
        unit++;
    }
    return value.toLocaleString(language || 'en', {maximumFractionDigits: unit === 0 ? 0 : 1}) + ' ' + units[unit];
}
