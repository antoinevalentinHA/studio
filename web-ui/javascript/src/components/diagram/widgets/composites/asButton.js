/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */


/**
 * What makes a button of an element that is drawn as something else: it can be reached with the
 * keyboard, activated from it, and is announced. The element keeps its own `onClick`.
 *
 * Not real buttons: those of the diagram are styled one by one, and some hold a second one.
 */
export const asButton = (label, {pressed, disabled} = {}) => ({
    role: 'button',
    tabIndex: 0,
    title: label,
    'aria-label': label,
    'aria-pressed': pressed === undefined ? undefined : !!pressed,
    'aria-disabled': disabled ? true : undefined,
    onKeyDown: event => {
        if (event.key === 'Enter' || event.key === ' ') {
            // A space would scroll the page
            event.preventDefault();
            event.stopPropagation();
            event.currentTarget.click();
        }
    }
});
