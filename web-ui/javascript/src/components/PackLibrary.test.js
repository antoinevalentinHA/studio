/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

import React from 'react';
import ReactDOM from 'react-dom';
import {act} from 'react-dom/test-utils';
import {Provider} from 'react-redux';

import PackLibrary from './PackLibrary';
import {actionAddFromLibrary, actionConvertInLibrary, actionRemoveFromLibrary, setAllowEnriched} from '../actions';

jest.mock('react-i18next', () => ({
    withTranslation: () => Component => {
        const React = require('react');
        return props => React.createElement(Component, {...props, t: key => key});
    }
}));
jest.mock('../actions');
jest.mock('../services/library');

const ARCHIVE = {uuid: 'u1', path: 'mine.zip', format: 'archive', title: 'Mine', version: 1, converted: false};

let container;
let answers;

/** Actions are thunks returning promises: here, the promise the test has prepared. */
const store = state => ({
    getState: () => state,
    subscribe: () => () => {},
    dispatch: action => action
});

const show = driver => act(() => {
    ReactDOM.render(<Provider store={store({
        device: {metadata: {driver, uuid: 'd', storage: {size: 100, taken: 1}}, packs: []},
        library: {metadata: {path: '/library'}, packs: [{uuid: 'u1', packs: [ARCHIVE]}]},
        settings: {allowEnriched: false}
    })}><PackLibrary/></Provider>, container);
});

const button = label => [...document.querySelectorAll('button')]
    .find(b => (b.getAttribute('aria-label') || b.textContent).startsWith(label));

const click = async label => {
    await act(async () => {
        button(label).click();
    });
};

const dialog = () => document.querySelector('[role=dialog]');

beforeEach(() => {
    localStorage.clear();
    jest.spyOn(console, 'log').mockImplementation(() => {});
    answers = {conversion: Promise.resolve('mine.pack')};
    actionConvertInLibrary.mockReset().mockImplementation(() => answers.conversion);
    actionAddFromLibrary.mockReset();
    setAllowEnriched.mockReset();
    actionRemoveFromLibrary.mockReset().mockImplementation(() => Promise.resolve());
    container = document.body.appendChild(document.createElement('div'));
});

afterEach(() => {
    ReactDOM.unmountComponentAtNode(container);
    container.remove();
    console.log.mockRestore();
});

describe('sending a pack that must be converted', () => {

    it('sends what the conversion produced', async () => {
        show('fs');

        await click('library.local.sendToDevice');

        expect(actionAddFromLibrary.mock.calls[0].slice(0, 4)).toEqual(['u1', 'mine.pack', 'fs', 'fs']);
    });

    it('sends nothing when the conversion failed', async () => {
        answers.conversion = Promise.resolve(undefined);
        show('fs');

        await click('library.local.sendToDevice');

        expect(actionConvertInLibrary).toHaveBeenCalledTimes(1);
        expect(actionAddFromLibrary).not.toHaveBeenCalled();
    });
});

describe('the question about the enriched format', () => {

    it('is only closed by Escape: nothing is chosen, converted or sent', async () => {
        show('raw');
        await click('library.local.sendToDevice');
        expect(dialog()).not.toBe(null);

        await act(async () => {
            document.dispatchEvent(new KeyboardEvent('keydown', {key: 'Escape', bubbles: true}));
        });

        expect(dialog()).toBe(null);
        expect(setAllowEnriched).not.toHaveBeenCalled();
        expect(actionConvertInLibrary).not.toHaveBeenCalled();
    });

    it('goes away at the answer, without waiting for the conversion', async () => {
        let end;
        answers.conversion = new Promise(resolve => { end = resolve; });
        show('raw');
        await click('library.local.sendToDevice');

        await click('dialogs.shared.yes');

        expect(dialog()).toBe(null);
        expect(setAllowEnriched).toHaveBeenCalledWith(true);
        expect(actionConvertInLibrary.mock.calls[0].slice(0, 4)).toEqual(['u1', 'mine.zip', 'raw', true]);
        expect(actionAddFromLibrary).not.toHaveBeenCalled();
        await act(async () => { end('mine.pack'); });
        expect(actionAddFromLibrary).toHaveBeenCalledTimes(1);
    });
});

it('gives the focus to the title of the library once a pack is removed', async () => {
    show('fs');

    await click('library.local.removePack – mine.zip');
    await click('dialogs.shared.yes');

    expect(actionRemoveFromLibrary.mock.calls[0][0]).toBe('mine.zip');
    expect(document.activeElement.textContent).toBe('library.local.title');
});
