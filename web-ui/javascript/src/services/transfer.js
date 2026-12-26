/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

import {fetchTransferState} from './device';
import {SUBSCRIBED} from './eventBusChannel';


/**
 * Follows a transfer the backend has accepted, until its outcome is known.
 *
 * <p>The event bus delivers only to whoever is subscribed at that moment, and the identifier needed to
 * subscribe arrives with the answer to the request. A transfer that was over by then used to leave the
 * page waiting for ever, refusing every other operation as "busy". So the outcome is also asked for,
 * once, right after subscribing: between the two, it cannot be missed.
 *
 * <p>onDone is called at most once, with {success, reason}. Returns false when the channel is down and
 * the outcome cannot be observed for now; the subscription stays recorded, so onDone may still come.
 */
export function followTransfer(channel, transferId, onProgress, onDone) {
    const progressAddress = 'storyteller.transfer.' + transferId + '.progress';
    const doneAddress = 'storyteller.transfer.' + transferId + '.done';

    let over = false;
    const handleProgress = (error, message) => {
        if (!over && message.body.progress < 1) {
            onProgress(message.body.progress);
        }
    };
    const finish = outcome => {
        if (over) {
            return;
        }
        over = true;
        console.log('transfer ' + transferId + ': backend reported ' + (outcome.success ? 'success' : 'failure'));
        // Release the subscriptions so repeated transfers cannot pile up.
        channel.unsubscribe(progressAddress, handleProgress);
        channel.unsubscribe(doneAddress, handleDone);
        onDone(outcome);
    };
    const handleDone = (error, message) => finish(message.body);

    channel.subscribe(progressAddress, handleProgress);
    const observable = channel.subscribe(doneAddress, handleDone) === SUBSCRIBED;

    fetchTransferState(transferId)
        .then(state => {
            if (state && state.done) {
                finish(state);
            }
        })
        // Not knowing the state says nothing about the transfer
        .catch(e => console.warn('transfer ' + transferId + ': state unavailable', e));

    return observable;
}
