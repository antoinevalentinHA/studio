/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

import React from 'react';
import ReactDOM from 'react-dom';
import {act} from 'react-dom/test-utils';

import Modal from './Modal';

jest.mock('react-i18next', () => ({
    withTranslation: () => Component => props => {
        const React = require('react');
        return <Component t={key => key} {...props}/>;
    }
}));

/** Specifications: news of the project may arrive while another dialog is open. */
describe('two dialogs at once', () => {

    let container;

    beforeEach(() => {
        container = document.createElement('div');
        document.body.appendChild(container);
    });

    afterEach(() => {
        ReactDOM.unmountComponentAtNode(container);
        container.remove();
    });

    const show = (...dialogs) => act(() => {
        ReactDOM.render(<>{dialogs.map(({id, onClose}) =>
            <Modal key={id} id={id} title={id} content={<p/>} buttons={[{label: 'ok', onClick: () => {}}]}
                   onClose={onClose || (() => {})}/>)}</>, container);
    });
    const press = key => act(() => {
        document.activeElement.dispatchEvent(new KeyboardEvent('keydown', {key, bubbles: true, cancelable: true}));
    });
    const focused = () => document.activeElement.closest('[role=dialog]').id + ' ' + document.activeElement.className;

    it('the one on top keeps the focus', () => {
        show({id: 'first'}, {id: 'second'});
        press('Tab');
        expect(focused()).toBe('modal-second close');
        document.querySelector('#modal-second .modal-footer button').focus();
        press('Tab');
        expect(focused()).toBe('modal-second close');
    });

    it('escaping closes them one by one', () => {
        const closed = [];
        const first = {id: 'first', onClose: () => closed.push('first')};
        const second = {id: 'second', onClose: () => { closed.push('second'); show(first); }};
        show(first, second);
        press('Escape');
        expect(closed).toEqual(['second']);
        press('Escape');
        expect(closed).toEqual(['second', 'first']);
    });
});
