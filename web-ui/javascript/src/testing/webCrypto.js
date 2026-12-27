/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

import nodeCrypto from 'crypto';

/** jsdom has no `crypto.subtle`, which names the assets of an archive. */
export const provideWebCrypto = () => {
    window.crypto = {
        subtle: {
            digest: (algorithm, data) => {
                const digest = nodeCrypto.createHash('sha1').update(Buffer.from(data)).digest();
                return Promise.resolve(new Uint8Array(digest).buffer);
            }
        }
    };
};
