/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

import React from 'react';
import PropTypes from "prop-types";
import {withTranslation} from "react-i18next";

import './Modal.css';


/** The open dialogs, the last one on top. News may arrive while another dialog is open. */
const open = [];

class Modal extends React.Component {

    dialog = React.createRef();

    componentDidMount() {
        // A dialog takes the focus, and gives it back to whatever opened it. The dialog itself is
        // focused rather than its first button, which may be the one that deletes something.
        this.openedFrom = document.activeElement;
        this.dialog.current.focus();
        // On the document, not on the dialog: the focus leaves it when the button that has it goes
        // away, as in a list whose items are dealt with one by one
        document.addEventListener('keydown', this.onKeyDown);
        open.push(this);
    }

    componentWillUnmount() {
        document.removeEventListener('keydown', this.onKeyDown);
        open.splice(open.indexOf(this), 1);
        if (this.openedFrom && document.contains(this.openedFrom)) {
            this.openedFrom.focus();
        }
    }

    onKeyDown = event => {
        if (open[open.length - 1] !== this) {
            return;
        }
        if (event.key === 'Escape') {
            // Not to the dialog below either, which is the one on top as soon as this one closes
            event.stopImmediatePropagation();
            this.props.onClose(event);
        } else if (event.key === 'Tab') {
            // The page behind is still there, and must not be reached
            const controls = [...this.dialog.current.querySelectorAll('a[href], button, input, select, textarea')]
                .filter(control => !control.disabled);
            const first = controls[0];
            const last = controls[controls.length - 1];
            // Including on the dialog itself, where the focus is at first
            const outside = !controls.includes(document.activeElement);
            if (event.shiftKey ? outside || document.activeElement === first : outside || document.activeElement === last) {
                event.preventDefault();
                (event.shiftKey ? last : first).focus();
            }
        }
    };

    render() {
        let classes = 'modal show ';
        if (this.props.className) {
            classes += this.props.className
        }
        return (
            <div className={classes} id={`modal-${this.props.id}`} tabIndex="-1" role="dialog" aria-modal="true"
                 aria-labelledby={`modal-${this.props.id}-title`} ref={this.dialog}>
                <div className="modal-dialog modal-dialog-centered" role="document">
                    <div className="modal-content">
                        <div className="modal-header">
                            <button type="button" className="close" aria-label={this.props.t('dialogs.shared.close')} onClick={this.props.onClose}>
                                <span aria-hidden="true">&times;</span>
                            </button>
                            <h4 className="modal-title" id={`modal-${this.props.id}-title`}>{this.props.title}</h4>
                        </div>
                        <div className="modal-body">
                            {this.props.content}
                        </div>
                        <div className="modal-footer">
                            {this.props.buttons.map((btn,idx) => <button key={`modal-button-${idx}`} type="button" className="btn btn-secondary" onClick={btn.onClick}>{btn.label}</button>)}
                        </div>
                    </div>
                </div>
            </div>
        );
    }
}

Modal.propTypes = {
    id: PropTypes.string.isRequired,
    title: PropTypes.string.isRequired,
    content: PropTypes.element.isRequired,
    buttons: PropTypes.array.isRequired,
    onClose: PropTypes.func.isRequired,
    className: PropTypes.string
};

export default withTranslation()(Modal);
