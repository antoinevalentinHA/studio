/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

import {Action, InputType} from '@projectstorm/react-canvas-core';


/**
 * The default action listens to the whole page, and there is no undo: a key meant for a button, a
 * field or a dialog would remove the selected node with all it holds.
 */
class DeleteSelectionAction extends Action {

    constructor() {
        super({
            type: InputType.KEY_DOWN,
            fire: ({event}) => {
                if (!isMeantForSelection(event)) {
                    return;
                }
                this.engine.getModel().getSelectedEntities()
                    .filter(entity => !entity.isLocked())
                    .forEach(entity => entity.remove());
                this.engine.repaintCanvas();
            }
        });
    }
}

const isMeantForSelection = event => {
    if (event.ctrlKey || event.shiftKey || event.altKey || event.metaKey || document.querySelector('[role=dialog]')) {
        return false;
    }
    const target = event.target;
    // Nothing has the focus, as when working with the mouse
    const nowhere = !target.closest || target === document.body || target === document.documentElement;
    if (event.key === 'Backspace') {
        return nowhere;
    }
    // From the keyboard, a node is reached through its name
    return event.key === 'Delete' && (nowhere || target.matches('[data-nodeid] .editable-text'));
};

export default DeleteSelectionAction;
