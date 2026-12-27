/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

import React from 'react';


/** What a pack is called on screen. */
export const packName = pack => pack.title && pack.title !== "MISSING_PACK_TITLE" ? pack.title : pack.uuid;

// aria-disabled rather than disabled: a button that becomes unavailable while it is being used, such
// as "move up" reaching the top, would otherwise lose the focus of the keyboard.
const PackAction = ({icon, label, pack, unavailable, onClick, symbol}) =>
    <button type="button" className="pack-action" title={label} aria-label={`${label} – ${pack}`}
            aria-disabled={!!unavailable} onClick={unavailable ? undefined : onClick}>
        <span className={icon && `glyphicon glyphicon-${icon}`} aria-hidden="true">{symbol}</span>
    </button>;

export default PackAction;
