/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

import {fetchTransferState} from './device';
import {SUBSCRIBED} from './eventBusChannel';


/** How often the backend is asked how a transfer went, in case nothing says so by itself. */
export const POLL_INTERVAL = 3000;

let followed = 0;

// The transfer goes on without the page, but nothing would then say not to unplug the device
const warnBeforeUnload = event => {
    event.preventDefault();
    event.returnValue = '';
};

/**
 * Follows a transfer the backend has accepted, until its outcome is known.
 *
 * <p>The event bus delivers only to whoever is subscribed at that moment. A transfer that was over
 * before the page could subscribe, or that ended while the connection was down — a computer that went
 * to sleep — would leave the page waiting for ever, refusing every other operation as "busy". So the
 * outcome is also asked for, regularly, until it is known.
 *
 * <p>onDone is called at most once, with {success, reason}, or with {success: false, lost: true} when
 * the backend knows nothing of this transfer: it was restarted. Returns false when the channel is down;
 * onDone will still be called.
 */
export function followTransfer(channel, transferId, onProgress, onDone) {
    const progressAddress = 'storyteller.transfer.' + transferId + '.progress';
    const doneAddress = 'storyteller.transfer.' + transferId + '.done';

    let over = false;
    let timer = null;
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
        clearTimeout(timer);
        followed--;
        if (followed === 0) {
            window.removeEventListener('beforeunload', warnBeforeUnload);
        }
        console.log('transfer ' + transferId + ': backend reported ' + (outcome.success ? 'success' : 'failure'));
        // Release the subscriptions so repeated transfers cannot pile up.
        channel.unsubscribe(progressAddress, handleProgress);
        channel.unsubscribe(doneAddress, handleDone);
        onDone(outcome);
    };
    const handleDone = (error, message) => finish(message.body);

    const ask = () => fetchTransferState(transferId)
        .then(state => {
            if (state && state.done) {
                finish(state);
            } else if (state && state.known === false) {
                finish({success: false, lost: true});
            }
        })
        // Not knowing the state says nothing about the transfer
        .catch(e => console.warn('transfer ' + transferId + ': state unavailable', e))
        .then(() => {
            if (!over) {
                timer = setTimeout(ask, POLL_INTERVAL);
            }
        });

    followed++;
    window.addEventListener('beforeunload', warnBeforeUnload);
    channel.subscribe(progressAddress, handleProgress);
    const observable = channel.subscribe(doneAddress, handleDone) === SUBSCRIBED;
    ask();

    return observable;
}
