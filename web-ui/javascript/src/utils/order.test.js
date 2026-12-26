/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

import {movePack} from './order';

it('moves an element by one place, either way', () => {
    expect(movePack(['a', 'b', 'c'], 0, 1)).toEqual(['b', 'a', 'c']);
    expect(movePack(['a', 'b', 'c'], 2, -1)).toEqual(['a', 'c', 'b']);
});

it('leaves the list alone at its ends, and never alters the original', () => {
    const list = ['a', 'b'];
    expect(movePack(list, 0, -1)).toEqual(['a', 'b']);
    expect(movePack(list, 1, 1)).toEqual(['a', 'b']);
    expect(movePack(list, 5, -1)).toEqual(['a', 'b']);
    movePack(list, 0, 1);
    expect(list).toEqual(['a', 'b']);
});
