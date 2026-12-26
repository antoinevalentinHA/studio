/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

import fs from 'fs';
import path from 'path';
import {displayedLanguage, LANGUAGES} from './language';

it('reduces what the browser says to a language that exists here', () => {
    expect(displayedLanguage('fr-FR')).toBe('fr');
    expect(displayedLanguage('fr_CA')).toBe('fr');
    expect(displayedLanguage('en-GB')).toBe('en');
    expect(displayedLanguage('de-DE')).toBe('en');
    expect(displayedLanguage(undefined)).toBe('en');
});

const translation = language => JSON.parse(fs.readFileSync(
    path.join(__dirname, '../../../src/main/resources/webroot/locales', language, 'translation.json'), 'utf8'));

/** {key: text} for every text of a translation, whatever its depth. */
const flatten = (node, prefix = '') => Object.keys(node).reduce((all, key) => typeof node[key] === 'object'
    ? {...all, ...flatten(node[key], prefix + key + '.')}
    : {...all, [prefix + key]: node[key]}, {});

LANGUAGES.filter(language => language !== 'en').forEach(language => {
    const reference = flatten(translation('en'));
    const translated = flatten(translation(language));

    it(`${language} has the same texts as English`, () => {
        expect(Object.keys(translated).sort()).toEqual(Object.keys(reference).sort());
    });

    it(`${language} fills the same blanks as English`, () => {
        const blanks = text => (text.match(/{{.*?}}/g) || []).sort();
        Object.keys(reference).forEach(key => expect([key, blanks(translated[key])]).toEqual([key, blanks(reference[key])]));
    });
});
