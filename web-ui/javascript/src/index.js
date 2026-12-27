/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

// Before any other style, which all assume it. Bundled: the page must work without a network
import 'bootstrap/dist/css/bootstrap.min.css';

import React, {Suspense} from 'react';
import ReactDOM from 'react-dom';
import { Provider } from 'react-redux';
import { createStore, applyMiddleware } from 'redux';
import thunkMiddleware from 'redux-thunk';

import App from './App';
import ErrorBoundary from './components/ErrorBoundary';
import rootReducer from './reducers';
import './i18n';

import './index.css';


const store = createStore(
    rootReducer,
    applyMiddleware(thunkMiddleware)
);

ReactDOM.render(
    <ErrorBoundary>
        <Provider store={store}>
            <Suspense fallback="Loading...">
                <App />
            </Suspense>
        </Provider>
    </ErrorBoundary>,
    document.getElementById('root')
);
