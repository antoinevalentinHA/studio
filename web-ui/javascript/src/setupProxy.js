/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */


/*
 * Read by `yarn start` only, which serves the page itself and hands the rest to STUdio.
 *
 * The `proxy` field of package.json did the same, but with it react-scripts 5 does not start on a
 * computer that has no address on a local network.
 */
const { createProxyMiddleware } = require('http-proxy-middleware');

// Not `localhost`: recent versions of Node may try ::1 first, where nothing listens (from PR 55, by lgnap)
const BACKEND = 'http://127.0.0.1:8080';

module.exports = function setupProxy(app) {
    app.use(createProxyMiddleware(['/api', '/eventbus', '/locales'], {
        target: BACKEND,
        ws: true,
        changeOrigin: true,
        logLevel: 'silent'
    }));
};
