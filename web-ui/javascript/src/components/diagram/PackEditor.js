/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

import React from 'react';
import {connect} from "react-redux";
import { toast } from 'react-toastify';
import {withTranslation} from "react-i18next";
import createEngine, { DefaultDiagramState } from '@projectstorm/react-diagrams';

import StageNodeFactory from "./factories/StageNodeFactory";
import ActionNodeFactory from "./factories/ActionNodeFactory";
import CoverNodeFactory from "./factories/CoverNodeFactory";
import MenuNodeFactory from "./factories/MenuNodeFactory";
import StoryNodeFactory from "./factories/StoryNodeFactory";
import StudioLinkFactory from "./factories/StudioLinkFactory";
import StudioLinkLayerFactory from "./factories/StudioLinkLayerFactory";
import ActionPortFactory from "./factories/ActionPortFactory";
import StagePortFactory from "./factories/StagePortFactory";
import PackDiagramModel from "./models/PackDiagramModel";
import PackDiagramWidget from "./widgets/PackDiagramWidget";
import DeleteSelectionAction from "./actions/DeleteSelectionAction";
import FixedZoomCanvasAction from "./actions/FixedZoomCanvasAction";
import IssueReportToast from "../IssueReportToast";
import Modal from "../Modal";
import {generateFilename} from "../../utils/packs";
import {writeToArchive} from "../../utils/writer";
import {
    actionLoadPackInEditor,
    actionUploadToLibrary,
    setEditorDiagram
} from "../../actions";

import './PackEditor.css';
import {asButton} from "./widgets/composites/asButton";


class PackEditor extends React.Component {

    constructor(props) {
        super(props);

        let engine = createEngine({registerDefaultZoomCanvasAction: false, registerDefaultDeleteItemsAction: false});

        engine.getActionEventBus().registerAction(new FixedZoomCanvasAction());
        engine.getActionEventBus().registerAction(new DeleteSelectionAction());

        // No loose links
        const state = engine.getStateMachine().getCurrentState();
        if (state instanceof DefaultDiagramState) {
            state.dragNewLink.config.allowLooseLinks = false;
        }

        let updateCanvas = () => {
            engine.repaintCanvas();
        };
        engine.getLayerFactories().deregisterFactory('diagram-links');
        engine.getLayerFactories().registerFactory(new StudioLinkLayerFactory());
        engine.getNodeFactories().registerFactory(new StageNodeFactory(updateCanvas));
        engine.getNodeFactories().registerFactory(new ActionNodeFactory(updateCanvas));
        engine.getNodeFactories().registerFactory(new CoverNodeFactory(updateCanvas));
        engine.getNodeFactories().registerFactory(new MenuNodeFactory(updateCanvas));
        engine.getNodeFactories().registerFactory(new StoryNodeFactory(updateCanvas));
        engine.getLinkFactories().registerFactory(new StudioLinkFactory());
        engine.getPortFactories().registerFactory(new StagePortFactory());
        engine.getPortFactories().registerFactory(new ActionPortFactory());

        this.state = {
            engine,
            diagram: null,
            showSaveConfirmDialog: false,
            showClearConfirmDialog: false
        };
    }

    componentDidMount() {
        if (this.props.editor.diagram) {
            let engine = this.state.engine;
            engine.setModel(this.props.editor.diagram);
            this.setState({
                engine,
                diagram: this.props.editor.diagram
            });
        }
    }

    componentWillReceiveProps(nextProps, nextContext) {
        if (nextProps.editor.diagram && nextProps.editor.diagram !== this.state.diagram) {
            let engine = this.state.engine;
            engine.setModel(nextProps.editor.diagram);
            this.setState({
                engine,
                diagram: nextProps.editor.diagram
            }, () => this.state.engine.repaintCanvas());
        }
    }

    /** Without an entry point, there is no pack: it is the first thing a device plays, and the uuid. */
    hasEntryPoint = () => {
        const { t } = this.props;
        if (this.state.engine.getModel().getEntryPoint()) {
            return true;
        }
        toast.error(t('toasts.editor.missingEntryPoint'));
        return false;
    };

    savePackToLibrary = () => {
        if (!this.hasEntryPoint()) {
            return;
        }
        // Pack path is either stored (when open from library) or generated
        let path = this.props.editor.filename || generateFilename(this.state.engine.getModel());
        // Confirmation dialog if pack already in library
        if (this.props.library.packs.filter(pack => pack.path === path).length > 0) {
            this.showSaveConfirmDialog();
        } else {
            this.doSavePackToLibrary();
        }
    };

    doSavePackToLibrary = () => {
        const { t } = this.props;
        // Pack path is either stored (when open from library) or generated
        let uuid = this.state.engine.getModel().getEntryPoint().getUuid();
        let path = this.props.editor.filename || generateFilename(this.state.engine.getModel());
        // Show toast
        let toastId = toast(t('toasts.editor.saving'), { autoClose: false });
        writeToArchive(this.state.engine.getModel())
            .then(blob => this.props.uploadPackToLibrary(uuid, path, blob))
            .then(uploaded => {
                // The cause of a failed upload has been reported already
                toast.update(toastId, uploaded
                    ? { type: toast.TYPE.SUCCESS, render: t('toasts.editor.saved'), autoClose: 5000 }
                    : { type: toast.TYPE.ERROR, render: t('toasts.editor.savingFailed'), autoClose: false });
            })
            .catch(e => {
                console.error('failed to save story pack to library', e);
                toast.update(toastId, { type: toast.TYPE.ERROR, render: <IssueReportToast content={<>{t('toasts.editor.savingFailed')}</>} error={e} />, autoClose: false });
            })
            .finally(() => {
                // Always hide confirmation dialog
                this.dismissSaveConfirmDialog();
            });
    };

    showClearConfirmDialog = () => {
        if (this.state.engine.getModel().getNodes().length > 0) {
            this.setState({showClearConfirmDialog: true});
        } else {
            this.clear();
        }
    };

    dismissClearConfirmDialog = () => {
        this.setState({showClearConfirmDialog: false});
    };

    clear = () => {
        this.dismissClearConfirmDialog();
        let model = new PackDiagramModel();

        this.props.setEditorDiagram(model);
    };

    exportPack = () => {
        const { t } = this.props;
        if (!this.hasEntryPoint()) {
            return;
        }
        let toastId = toast(t('toasts.editor.exporting'), { autoClose: false });
        writeToArchive(this.state.engine.getModel())
            .then(blob => {
                toast.update(toastId, { type: toast.TYPE.SUCCESS, render: t('toasts.editor.exported'), autoClose: 5000});
                var a = document.getElementById('download');
                a.href = URL.createObjectURL(blob);
                a.download = this.props.editor.filename || generateFilename(this.state.engine.getModel());
                a.click();
                URL.revokeObjectURL(a.href);
            })
            .catch(e => {
                console.error('failed to export story pack', e);
                toast.update(toastId, { type: toast.TYPE.ERROR, render: <IssueReportToast content={<>{t('toasts.editor.exportingFailed')}</>} error={e} />, autoClose: false });
            });
    };

    showImportFileSelector = () => {
        document.getElementById('upload').click();
    };

    packImportFileSelected = (event) => {
        const { t } = this.props;
        let file = event.target.files[0];
        console.log('Selected import file name = ' + file.name);
        console.log(file.type);
        if (['application/zip', 'application/x-zip-compressed'].indexOf(file.type) === -1) {
            toast.error(t('toasts.editor.loadingWrongType'));
            return;
        }

        this.importPack(file);
    };

    importPack = (file) => {
        this.props.loadPackInEditor(file, file.name);
    };

    showSaveConfirmDialog = () => {
        this.setState({showSaveConfirmDialog: true});
    };

    dismissSaveConfirmDialog = () => {
        this.setState({showSaveConfirmDialog: false});
    };

    render() {
        const { t } = this.props;
        return (
            <div className="custom-pack-editor">
                {this.state.showSaveConfirmDialog &&
                <Modal id="confirm-library-pack-overwrite"
                       title={t('dialogs.editor.save.title')}
                       content={<p>{t('dialogs.editor.save.content')}</p>}
                       buttons={[
                           { label: t('dialogs.shared.no'), onClick: this.dismissSaveConfirmDialog},
                           { label: t('dialogs.shared.yes'), onClick: this.doSavePackToLibrary}
                       ]}
                       onClose={this.dismissSaveConfirmDialog}
                />}
                {this.state.showClearConfirmDialog &&
                <Modal id="confirm-pack-clear"
                       title={t('dialogs.editor.clear.title')}
                       content={<p>{t('dialogs.editor.clear.content')}</p>}
                       buttons={[
                           { label: t('dialogs.shared.no'), onClick: this.dismissClearConfirmDialog},
                           { label: t('dialogs.shared.yes'), onClick: this.clear}
                       ]}
                       onClose={this.dismissClearConfirmDialog}
                />}
                <div className="controls">
                    {/* eslint-disable-next-line */}
                    <a id="download" style={{visibility: 'hidden', position: 'absolute'}} />
                    <span {...asButton(t('editor.actions.save'))} className="btn btn-default glyphicon glyphicon-floppy-disk" onClick={this.savePackToLibrary}/>
                    <input type="file" id="upload" style={{visibility: 'hidden', position: 'absolute'}} onChange={this.packImportFileSelected} />
                    <span {...asButton(t('editor.actions.import'))} className="btn btn-default glyphicon glyphicon-import" onClick={this.showImportFileSelector}/>
                    <span {...asButton(t('editor.actions.export'))} className="btn btn-default glyphicon glyphicon-export" onClick={this.exportPack}/>
                    <span {...asButton(t('editor.actions.clear'))} className="btn btn-default glyphicon glyphicon-trash" onClick={this.showClearConfirmDialog}/>
                </div>

                <PackDiagramWidget diagramEngine={this.state.engine}/>
            </div>
        );
    }
}

const mapStateToProps = (state, ownProps) => ({
    editor: state.editor,
    library: state.library
});

const mapDispatchToProps = (dispatch, ownProps) => ({
    setEditorDiagram: (diagram) => dispatch(setEditorDiagram(diagram)),
    loadPackInEditor: (packData, filename) => dispatch(actionLoadPackInEditor(packData, filename, ownProps.t)),
    uploadPackToLibrary: (uuid, path, packData) => dispatch(actionUploadToLibrary(uuid, path, packData, ownProps.t))
});

export default withTranslation()(
    connect(
        mapStateToProps,
        mapDispatchToProps
    )(PackEditor)
)
