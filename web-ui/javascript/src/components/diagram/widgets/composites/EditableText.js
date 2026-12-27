/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

import React from 'react';
import { useTranslation } from 'react-i18next';


const EditableText = ({value, onChange, engine}) => {

    const [beingEdited, setBeingEdited] = React.useState(false);

    const [wasEdited, setWasEdited] = React.useState(false);

    const onClick = (e) => setBeingEdited(true);
    // When the key is released: the release would otherwise reach the field, and close it
    const onTextKeyUp = (e) => {
        if (e.key === 'Enter' || e.key === ' ') {
            setBeingEdited(true);
        }
    };
    const onTextKeyDown = (e) => {
        if (e.key === ' ') {
            // A space would scroll the page
            e.preventDefault();
        }
    };
    const onKeyUp = (e) => {
        if (e.key === 'Enter' || e.key === 'Escape') {
            engine.getModel().setLocked(false);
            setWasEdited(true);
            setBeingEdited(false);
        }
    };
    const onFocus = (e) => {
        // Lock model when typing text to avoid deletion of selection
        engine.getModel().setLocked(true);
    };
    const onBlur = (e) => {
        setWasEdited(false);
        engine.getModel().setLocked(false);
        setBeingEdited(false);
    };

    const { t } = useTranslation();

    return beingEdited
        ? <input type="text"
                 autoFocus={true}
                 className={'editable-text-input'}
                 value={value}
                 onChange={onChange}
                 onKeyUp={onKeyUp}
                 onFocus={onFocus}
                 onBlur={onBlur} />
        : <span title={t('editor.diagram.editText')}
                className={'editable-text'}
                role="button"
                tabIndex={0}
                // Only when it was closed from the keyboard, which would be nowhere otherwise
                ref={element => { if (element && wasEdited) { element.focus(); } }}
                onBlur={() => setWasEdited(false)}
                onKeyDown={onTextKeyDown}
                onKeyUp={onTextKeyUp}
                onClick={onClick}>
            {value}
        </span>;
};

export default EditableText;