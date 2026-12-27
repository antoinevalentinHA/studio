import React from 'react';
import ReactDOM from 'react-dom';
import {act} from 'react-dom/test-utils';
import {Provider} from 'react-redux';
import {createStore} from 'redux';

jest.mock('../services/device');
jest.mock('react-i18next', () => ({
    withTranslation: () => Component => props =>
        require('react').createElement(Component, {...props, t: (key, o) => key + (o && o.count !== undefined ? ':' + o.count : ''), i18n: {language: 'en'}})
}));

import {fetchDeviceCheck, putBack, restoreIndex, setAside} from '../services/device';
import DeviceCheck from './DeviceCheck';

/*
 * What the page says of a device whose index and content do not agree. Moving a folder off the card is
 * the only thing here that changes it: it must never be offered when the index is what is wrong.
 */
describe('DeviceCheck', () => {

    const NOTHING = {indexProblem: null, leftovers: [], missing: [], incomplete: [], restorable: []};
    let container;

    const settle = () => act(async () => { for (let i = 0; i < 10; i++) { await Promise.resolve(); } });
    // The refresh of the device is an asynchronous action, not what is looked at here
    const store = {...createStore(() => ({})), dispatch: () => Promise.resolve()};
    const show = async check => {
        fetchDeviceCheck.mockImplementation(() => check instanceof Error ? Promise.reject(check) : Promise.resolve(check));
        act(() => {
            ReactDOM.render(
                <Provider store={store}><DeviceCheck device={{packs: []}}/></Provider>, container);
        });
        await settle();
    };
    const button = label => [...document.querySelectorAll('button')].find(b => b.textContent.includes(label));
    const click = async label => {
        act(() => { button(label).dispatchEvent(new MouseEvent('click', {bubbles: true})); });
        await settle();
    };

    beforeEach(() => {
        jest.spyOn(console, 'warn').mockImplementation(() => {});
        jest.spyOn(console, 'error').mockImplementation(() => {});
        container = document.body.appendChild(document.createElement('div'));
        setAside.mockReset();
    });

    afterEach(() => {
        ReactDOM.unmountComponentAtNode(container);
        container.remove();
        console.warn.mockRestore();
        console.error.mockRestore();
    });

    it('says nothing of a healthy device', async () => {
        await show(NOTHING);
        expect(container.textContent).toBe('');
    });

    it('says that the check could not be made, rather than nothing', async () => {
        await show(new Error('unplugged'));
        expect(container.textContent).toContain('library.device.check.failed');
    });

    it('explains a damaged index, and offers to move nothing', async () => {
        await show({...NOTHING, indexProblem: 'DAMAGED'});
        await click('library.device.check.index');

        expect(document.body.textContent).toContain('dialogs.deviceCheck.indexProblem.DAMAGED');
        expect(button('dialogs.deviceCheck.setAside')).toBeUndefined();
        expect(button('dialogs.deviceCheck.removeEntry')).toBeUndefined();
    });

    it('offers the packs a former list names, when the index is damaged', async () => {
        restoreIndex.mockImplementation(() => Promise.resolve({count: 1}));
        await show({...NOTHING, indexProblem: 'EMPTY', restorable: [{uuid: 'u', title: 'Suzanne'}]});
        await click('library.device.check.index');
        expect(document.body.textContent).toContain('Suzanne');

        await click('dialogs.deviceCheck.restoreIndex');

        expect(restoreIndex).toHaveBeenCalledTimes(1);
    });

    it('offers to list again a leftover it recognises, and only that one', async () => {
        putBack.mockImplementation(() => Promise.resolve({success: true}));
        await show({...NOTHING, leftovers: [
            {name: 'AAAABBBB', size: 1, index: false, pack: {uuid: 'u', title: 'Suzanne'}},
            {name: 'CCCCDDDD', size: 1, index: false, pack: null}
        ]});
        await click('library.device.check.found:2');
        expect([...document.querySelectorAll('button')].filter(b => b.textContent.includes('putBack')).length).toBe(1);

        await click('dialogs.deviceCheck.putBack');

        expect(putBack).toHaveBeenCalledWith('AAAABBBB');
    });

    it('moves the folder of an incomplete pack by its name', async () => {
        setAside.mockImplementation(() => Promise.resolve({path: '/home/me'}));
        await show({...NOTHING, incomplete: [{uuid: 'u', title: 'Suzanne', folderName: 'CCCCDDDD'}]});
        await click('library.device.check.found:1');
        expect(document.body.textContent).toContain('Suzanne');

        await click('dialogs.deviceCheck.setAside');

        expect(setAside).toHaveBeenCalledWith('CCCCDDDD');
    });
});
