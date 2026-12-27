/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

import React from 'react';
import PropTypes from "prop-types";
import {connect} from "react-redux";
import {withTranslation} from "react-i18next";
import {toast} from "react-toastify";

import {actionRefreshDevice, actionRemoveFromDevice} from "../actions";
import {fetchDeviceCheck, putBack, restoreIndex, setAside} from "../services/device";
import {formatSize} from "../utils/size";
import IssueReportToast from "./IssueReportToast";
import Modal from "./Modal";


/**
 * Says when the device holds something its index does not account for, and offers to deal with it.
 *
 * <p>Nothing is done without a click: the origin of a leftover is not known. It is moved to this
 * computer rather than deleted, so the choice can be undone by hand.
 */
class DeviceCheck extends React.Component {

    state = { check: null, failed: false, open: false, busy: false };

    componentDidMount() {
        this.refresh();
    }

    componentDidUpdate(previous) {
        // The list is set again after every operation on the device
        if (previous.device.packs !== this.props.device.packs) {
            this.refresh();
        }
    }

    componentWillUnmount() {
        this.unmounted = true;
    }

    refresh = () => {
        return fetchDeviceCheck()
            .then(check => {
                if (!this.unmounted) {
                    this.setState({check, failed: false});
                }
            })
            // Only a check: the device remains usable without it. But "nothing to report" is not
            // what a check that could not be made may look like.
            .catch(e => {
                console.warn('failed to check the device', e);
                if (!this.unmounted) {
                    this.setState({check: null, failed: true});
                }
            });
    };

    onSetAside = name => () => this.run(setAside(name), 'setAside');

    onPutBack = name => () => this.run(putBack(name), 'putBack');

    onRestoreIndex = () => this.run(restoreIndex(), 'indexRestored');

    /** The key names the toast of a success, with what was answered, and that of a failure. */
    run = (operation, key) => {
        const { t } = this.props;
        this.setState({busy: true});
        operation
            .then(answer => toast.success(t('toasts.device.' + key, answer), {autoClose: false}))
            .catch(e => {
                console.error('failed: ' + key, e);
                toast.error(<IssueReportToast content={<>{t('toasts.device.' + key + 'Failed')}</>} error={e} showDetails />, {autoClose: false});
            })
            .then(this.props.refreshDevice)
            .then(this.refresh)
            .then(() => !this.unmounted && this.setState({busy: false}));
    };

    onRemoveEntry = pack => () => {
        this.setState({busy: true});
        this.props.removeFromDevice(pack.uuid)
            .then(this.refresh)
            .then(() => !this.unmounted && this.setState({busy: false}));
    };

    close = () => this.setState({open: false});

    render() {
        const { t } = this.props;
        const { check, failed, open, busy } = this.state;
        const problem = check && check.indexProblem;
        const count = check ? check.leftovers.length + check.missing.length + check.incomplete.length + (problem ? 1 : 0) : 0;
        return (
            <div className="device-check">
                <div role="status">
                    {failed && <p className="text-warning">{t('library.device.check.failed')}</p>}
                    {count > 0 &&
                    <button type="button" className={`btn btn-${problem ? 'danger' : 'warning'} btn-sm`} onClick={() => this.setState({open: true})}>
                        <span className="glyphicon glyphicon-warning-sign" aria-hidden="true"/> {t(problem ? 'library.device.check.index' : 'library.device.check.found', {count})}
                    </button>}
                </div>
                {open && check &&
                <Modal id="device-check"
                       title={t('dialogs.deviceCheck.title')}
                       content={<div>
                           {count === 0 && <p>{t('dialogs.deviceCheck.nothing')}</p>}
                           {problem && <>
                               <p>{t('dialogs.deviceCheck.indexProblem.' + problem)}</p>
                               {check.restorable.length > 0
                                   ? <>
                                       <p>{t('dialogs.deviceCheck.restorable', {count: check.restorable.length})}</p>
                                       <ul>{check.restorable.map(pack => <li key={pack.uuid}>{pack.title || pack.uuid}</li>)}</ul>
                                       <button type="button" className="btn btn-primary" disabled={busy} onClick={this.onRestoreIndex}>
                                           {t('dialogs.deviceCheck.restoreIndex')}
                                       </button>
                                   </>
                                   : <p><strong>{t('dialogs.deviceCheck.indexProblem.advice')}</strong></p>}
                           </>}
                           {check.incomplete.length > 0 && <>
                               <p>{t('dialogs.deviceCheck.incomplete')}</p>
                               <ul className="list-unstyled device-check-list">
                                   {check.incomplete.map(pack => <li key={pack.uuid}>
                                       <span>{pack.title || pack.uuid} (<code>{pack.folderName}</code>)</span>
                                       <button type="button" className="btn btn-primary btn-sm" disabled={busy} onClick={this.onSetAside(pack.folderName)}>
                                           {t('dialogs.deviceCheck.setAside')}
                                       </button>
                                   </li>)}
                               </ul>
                           </>}
                           {check.leftovers.length > 0 && <>
                               <p>{t('dialogs.deviceCheck.leftovers')}</p>
                               <ul className="list-unstyled device-check-list">
                                   {check.leftovers.map(leftover => <li key={leftover.name}>
                                       <span>
                                           <strong>{t(leftover.index ? 'dialogs.deviceCheck.index' : 'dialogs.deviceCheck.folder')}</strong>
                                           {' '}<code>{leftover.name}</code> ({formatSize(leftover.size, this.props.i18n.language)})
                                       </span>
                                       {leftover.pack && <>
                                           <span>{leftover.pack.title || leftover.pack.uuid}</span>
                                           <button type="button" className="btn btn-default btn-sm" disabled={busy} onClick={this.onPutBack(leftover.name)}>
                                               {t('dialogs.deviceCheck.putBack')}
                                           </button>
                                       </>}
                                       <button type="button" className="btn btn-primary btn-sm" disabled={busy} onClick={this.onSetAside(leftover.name)}>
                                           {t('dialogs.deviceCheck.setAside')}
                                       </button>
                                   </li>)}
                               </ul>
                           </>}
                           {check.missing.length > 0 && <>
                               <p>{t('dialogs.deviceCheck.missing')}</p>
                               <ul className="list-unstyled device-check-list">
                                   {check.missing.map(pack => <li key={pack.uuid}>
                                       <span>{pack.title || pack.uuid}</span>
                                       <button type="button" className="btn btn-default btn-sm" disabled={busy} onClick={this.onRemoveEntry(pack)}>
                                           {t('dialogs.deviceCheck.removeEntry')}
                                       </button>
                                   </li>)}
                               </ul>
                           </>}
                       </div>}
                       buttons={[{ label: t('dialogs.shared.close'), onClick: this.close }]}
                       onClose={this.close}
                />}
            </div>
        );
    }
}

DeviceCheck.propTypes = {
    device: PropTypes.object.isRequired
};

const mapDispatchToProps = (dispatch, ownProps) => ({
    refreshDevice: () => dispatch(actionRefreshDevice(ownProps.t)),
    removeFromDevice: (uuid) => dispatch(actionRemoveFromDevice(uuid, ownProps.t))
});

export default withTranslation()(
    connect(
        null,
        mapDispatchToProps
    )(DeviceCheck)
);
