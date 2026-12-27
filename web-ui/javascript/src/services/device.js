/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

import {handleJsonOrError} from "../utils/fetch";

export const fetchDeviceInfos = () => {
    return fetch('/api/device/infos')
        .then(handleJsonOrError);
};

export const fetchDevicePacks = () => {
    return fetch('/api/device/packs')
        .then(handleJsonOrError);
};

export const addFromLibrary = (uuid, path) => {
    return fetch('/api/device/addFromLibrary', {
        method: "POST",
        headers: { "Content-Type" : "application/json" },
        body: JSON.stringify({uuid, path})
    })
        .then(handleJsonOrError);
};

export const removeFromDevice = (uuid) => {
    return fetch('/api/device/removeFromDevice', {
        method: "POST",
        headers: { "Content-Type" : "application/json" },
        body: JSON.stringify({uuid})
    })
        .then(handleJsonOrError);
};

export const reorderPacks = (uuids) => {
    return fetch('/api/device/reorder', {
        method: "POST",
        headers: { "Content-Type" : "application/json" },
        body: JSON.stringify({uuids})
    })
        .then(handleJsonOrError);
};

export const addToLibrary = (uuid, driver) => {
    return fetch('/api/device/addToLibrary', {
        method: "POST",
        headers: { "Content-Type" : "application/json" },
        body: JSON.stringify({uuid, driver})
    })
        .then(handleJsonOrError);
};

/** Where a transfer stands: {done: false}, or {done: true, success, reason}. */
export const fetchTransferState = (transferId) => {
    return fetch('/api/device/transfers/' + encodeURIComponent(transferId))
        .then(handleJsonOrError);
};

/** What the device holds that its index does not account for: {leftovers, missing, incomplete}, or {indexProblem, restorable}. */
export const fetchDeviceCheck = () => {
    return fetch('/api/device/check')
        .then(handleJsonOrError);
};

/** Moves a leftover to this computer. Answers with the folder it is now in. */
export const setAside = (name) => {
    return fetch('/api/device/setAside', {
        method: "POST",
        headers: { "Content-Type" : "application/json" },
        body: JSON.stringify({name})
    })
        .then(handleJsonOrError);
};

/** Gives back to the device its last known list of packs. Answers with how many it names. */
export const restoreIndex = () => {
    return fetch('/api/device/restoreIndex', {
        method: "POST",
        headers: { "Content-Type" : "application/json" },
        body: '{}'
    })
        .then(handleJsonOrError);
};

/** Lists again a leftover recognised as a pack this device had. */
export const putBack = (name) => {
    return fetch('/api/device/putBack', {
        method: "POST",
        headers: { "Content-Type" : "application/json" },
        body: JSON.stringify({name})
    })
        .then(handleJsonOrError);
};
