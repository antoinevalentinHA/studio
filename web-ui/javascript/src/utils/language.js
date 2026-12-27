/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

/** The languages the application is translated into. */
export const LANGUAGES = ['en', 'fr'];

/** The one among them that is displayed: the browser says "fr-FR" or "fr-CA", never just "fr". */
export function displayedLanguage(language) {
    const base = (language || '').toLowerCase().split(/[-_]/)[0];
    return LANGUAGES.includes(base) ? base : 'en';
}
