/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

import React from 'react';
import PropTypes from "prop-types";
import {toast} from "react-toastify";
import {withTranslation} from "react-i18next";
import { DiagramEngine, PortModel, PortWidget } from '@projectstorm/react-diagrams';

import ActionPortModel from "../models/ActionPortModel";
import StagePortModel from "../models/StagePortModel";
import {asButton} from "./composites/asButton";
import {activatePort} from "./composites/linking";


class StudioPortWidget extends React.Component {

    constructor(props) {
        super(props);
        this.state = {
            selected: false
        };
    }

    editSelected = (selected) => {
        return () => this.setState({ selected });
    };

    // From the keyboard only: a click of the mouse is the beginning, or the end, of a drag
    onKeyDown = (event) => {
        const { t, engine, model } = this.props;
        if (event.key !== 'Enter' && event.key !== ' ') {
            return;
        }
        event.preventDefault();
        event.stopPropagation();
        const outcome = activatePort(engine, model);
        (outcome === 'refused' ? toast.error : toast.info)(t('toasts.editor.link.' + outcome));
        engine.repaintCanvas();
        this.forceUpdate();
    };

    getLabel = () => {
        const { t, model } = this.props;
        const others = Object.values(model.getLinks())
            .map(link => model.inbound ? link.getForwardSourcePort() : link.getForwardTargetPort())
            .filter(port => port)
            .map(port => port.getParent().getName());
        return `${model.label} – ${t(model.inbound ? 'editor.diagram.port.in' : 'editor.diagram.port.out')}`
            + (others.length > 0 ? ` – ${t('editor.diagram.port.linked')} ${others.join(', ')}` : '');
    };

    render() {
        let classes = 'custom-port ';
        if (this.props.model instanceof ActionPortModel) {
            classes += 'action-port ';
        } else if (this.props.model instanceof StagePortModel) {
            classes += 'stage-port ';
        }
        if (this.state.selected) {
            classes += 'selected ';
        }
        if (this.props.className) {
            classes += this.props.className
        }
        return (
            <PortWidget
                className={classes}
                port={this.props.model}
                engine={this.props.engine}>
                <div
                    className="pad"
                    {...asButton(this.getLabel())}
                    title={this.props.model.label}
                    onKeyDown={this.onKeyDown}
                    onFocus={this.editSelected(true)}
                    onBlur={this.editSelected(false)}
                    onMouseEnter={this.editSelected(true)}
                    onMouseLeave={this.editSelected(false)}
                />
            </PortWidget>
        )
    }

}

StudioPortWidget.propTypes = {
    model: PropTypes.instanceOf(PortModel).isRequired,
    engine: PropTypes.instanceOf(DiagramEngine).isRequired,
    className: PropTypes.string
};

export default withTranslation()(StudioPortWidget);
