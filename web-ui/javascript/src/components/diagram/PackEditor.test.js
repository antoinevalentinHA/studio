/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

/*
 * Characterization of the editor as a user meets it: the real diagram library, rendered in jsdom,
 * which has no layout. Dragging a link is therefore out of reach here. The code is recorded as it is;
 * a believed defect says KNOWN GAP.
 */

import React from 'react';
import ReactDOM from 'react-dom';
import {act, Simulate} from 'react-dom/test-utils';
import {Provider} from 'react-redux';
import {combineReducers, createStore} from 'redux';
import {toast} from 'react-toastify';

import PackEditor from './PackEditor';
import PackDiagramModel from './models/PackDiagramModel';
import editor from '../../reducers/editor';
import library from '../../reducers/library';
import viewer from '../../reducers/viewer';
import {actionUploadToLibrary, setEditorDiagram} from '../../actions';
import {writeToArchive} from '../../utils/writer';
import {simplifiedSample} from '../../utils/sample';

jest.mock('react-i18next', () => {
    const t = (key, values) => values && values.count !== undefined ? `${key}:${values.count}` : key;
    return {
        withTranslation: () => Component => {
            const React = require('react');
            return props => React.createElement(Component, {...props, t});
        },
        useTranslation: () => ({t})
    };
});
// The diagram library expects the module webpack gives it, which jest does not, and jsdom has no sizes
jest.mock('resize-observer-polyfill', () => ({
    __esModule: true,
    default: class {
        observe() {}
        disconnect() {}
    }
}));
jest.mock('../../utils/writer');
jest.mock('../../actions', () => ({
    ...jest.requireActual('../../actions'),
    actionUploadToLibrary: jest.fn()
}));

let container;
let store;
let upload;

const show = (diagram, filename, packs = []) => {
    // An action that is a promise is given back as is, in place of the thunks of the application
    const inner = createStore(combineReducers({editor, library, viewer}), {library: {metadata: null, packs}});
    store = {...inner, dispatch: action => typeof action.then === 'function' ? action : inner.dispatch(action)};
    store.dispatch(setEditorDiagram(diagram, filename));
    act(() => {
        ReactDOM.render(<Provider store={store}><PackEditor/></Provider>, container);
    });
};

const model = () => store.getState().editor.diagram;
const titled = title => container.querySelector(`[title="${title}"]`);
const click = async element => {
    await act(async () => { Simulate.click(element); });
};
const change = (selector, value) => act(() => {
    Simulate.change(container.querySelector(selector), {target: {value}});
});
const blur = selector => act(() => { Simulate.blur(container.querySelector(selector)); });
const dialog = () => document.querySelector('[role=dialog]');
const answer = async label => click([...dialog().querySelectorAll('.modal-footer button')].find(b => b.textContent === label));

/** Drops a node of the tray on the diagram. */
const drop = type => act(() => {
    Simulate.drop(container.querySelector('.diagram-drop-zone'), {
        clientX: 200, clientY: 100,
        dataTransfer: {getData: format => format === 'storm-diagram-node' ? JSON.stringify({type}) : ''}
    });
});

beforeEach(() => {
    ['log', 'error', 'warn'].forEach(level => jest.spyOn(console, level).mockImplementation(() => {}));
    ['error', 'success', 'update', 'info'].forEach(kind => jest.spyOn(toast, kind).mockImplementation(() => 'id'));
    upload = Promise.resolve(true);
    actionUploadToLibrary.mockReset().mockImplementation(() => upload);
    writeToArchive.mockReset().mockImplementation(() => Promise.resolve('the archive'));
    container = document.body.appendChild(document.createElement('div'));
});

afterEach(async () => {
    // The library puts off some work, and does it even once the editor is gone
    await act(async () => { await new Promise(resolve => setTimeout(resolve, 5)); });
    ReactDOM.unmountComponentAtNode(container);
    container.remove();
    jest.restoreAllMocks();
});

describe('the pack', () => {

    it('shows its metadata, and takes what is typed', () => {
        show(simplifiedSample(), 'sample.zip');
        expect(container.querySelector('#pack-title').value).toBe('SimplifiedSamplePack');
        expect(container.querySelector('#pack-filename').value).toBe('sample.zip');

        change('#pack-title', 'Mine');
        change('#pack-version', '4');
        change('#pack-description', 'About');

        expect([model().title, model().version, model().description]).toEqual(['Mine', 4, 'About']);
        expect(container.querySelector('#pack-title').value).toBe('Mine');
    });

    it('proposes another file name after a new title, under a new identity', async () => {
        show(simplifiedSample(), 'sample.zip');
        const uuid = model().getEntryPoint().getUuid();
        change('#pack-title', 'My pack');

        blur('#pack-title');
        expect(dialog()).not.toBe(null);
        await answer('dialogs.shared.yes');

        const renewed = model().getEntryPoint().getUuid();
        expect(renewed).not.toBe(uuid);
        expect(store.getState().editor.filename).toBe(`My_pack-${renewed}-v1.zip`);
        expect(dialog()).toBe(null);
    });

    it('is locked while a text is typed, so that the delete key does not remove nodes', () => {
        show(simplifiedSample(), 'sample.zip');

        act(() => { Simulate.focus(container.querySelector('#pack-description')); });
        expect(model().isLocked()).toBe(true);
        blur('#pack-description');
        expect(model().isLocked()).toBe(false);
    });

    it('proposes no file name without an entry point, whose uuid is part of it', () => {
        show(new PackDiagramModel(), '');

        blur('#pack-title');

        expect(dialog()).toBe(null);
    });

    it('has version 1 when the field is left empty', () => {
        show(simplifiedSample(), 'sample.zip');

        change('#pack-version', '');
        blur('#pack-version');

        expect(model().version).toBe(1);
    });
});

describe('the tray', () => {

    it('adds each kind of node', () => {
        show(new PackDiagramModel(), '');

        ['cover', 'menu', 'story', 'stage', 'action'].forEach(drop);

        expect(model().getNodes().map(node => [node.getType(), node.getName()])).toEqual([
            ['cover', 'Cover node'], ['menu', 'Menu node'], ['story', 'Story node'], ['stage', 'Stage node'], ['action', 'Action node']]);
        expect(model().getNodes()[1].optionsOut.length).toBe(2);
        expect(model().getNodes()[3].isSquareOne()).toBe(false);
        expect(model().getNodes()[4].optionsOut.length).toBe(1);
    });

    it('makes the first stage the entry point, and refuses a second one', () => {
        show(new PackDiagramModel(), '');

        drop('stage');
        drop('cover');

        expect(model().getNodes().length).toBe(1);
        expect(model().getEntryPoint().getType()).toBe('stage');
        expect(toast.error).toHaveBeenCalledWith('toasts.editor.tooManyEntryPoints');
    });

    it('explains each node', async () => {
        show(new PackDiagramModel(), '');

        await click(container.querySelector('.tray-item-menu .help'));

        expect(dialog().textContent).toContain('dialogs.editor.help.menu.content');
        await answer('dialogs.shared.ok');
        expect(dialog()).toBe(null);
    });
});

describe('verifying', () => {

    it('finds nothing in the sample', async () => {
        show(simplifiedSample(), 'sample.zip');

        await click(titled('editor.tools.verify'));

        expect(store.getState().editor.errors).toEqual({});
        expect(toast.success).toHaveBeenCalledWith('toasts.editor.verifyDiagramOK');
    });

    it('marks what is missing on each node', async () => {
        show(new PackDiagramModel(), '');
        ['cover', 'menu', 'action'].forEach(drop);

        await click(titled('editor.tools.verify'));

        const errors = store.getState().editor.errors;
        const [cover, menu, action] = model().getNodes().map(node => Object.keys(errors[node.getID()]).sort());
        expect(cover).toEqual(['assets', 'okPort']);
        expect(menu).toEqual(['assets_0', 'assets_1', 'fromPort', 'optionsOut_0', 'optionsOut_1']);
        expect(action).toEqual(['optionsIn', 'optionsOut_0']);
        expect(toast.error).toHaveBeenCalledWith('toasts.editor.verifyDiagramErrors:3');
        expect(container.querySelectorAll('.studio-node.error').length).toBe(3);
    });

    it('says what an empty diagram lacks first', async () => {
        show(new PackDiagramModel(), '');

        await click(titled('editor.tools.verify'));

        expect(toast.error).toHaveBeenCalledWith('toasts.editor.missingEntryPoint');
    });

    it('does so with a story alone too', async () => {
        show(new PackDiagramModel(), '');
        drop('story');

        await click(titled('editor.tools.verify'));

        expect(toast.error).toHaveBeenCalledWith('toasts.editor.missingEntryPoint');
    });
});

describe('copying the selection', () => {

    it('adds the copy beside the original, and selects it instead', async () => {
        show(new PackDiagramModel(), '');
        drop('menu');
        const original = model().getNodes()[0];
        original.setSelected(true);

        await click(titled('editor.tools.clone'));

        const copy = model().getNodes()[1];
        expect([copy.getX() - original.getX(), copy.getY() - original.getY()]).toEqual([100, 100]);
        expect([original.isSelected(), copy.isSelected()]).toEqual([false, true]);
    });

    it('is refused for a cover', async () => {
        show(new PackDiagramModel(), '');
        drop('cover');
        model().getNodes()[0].setSelected(true);

        await click(titled('editor.tools.clone'));

        expect(model().getNodes().length).toBe(1);
        expect(toast.error).toHaveBeenCalledWith('toasts.editor.cannotCloneCoverNode');
    });
});

describe('saving', () => {

    it('sends the archive to the library, under the name of the file', async () => {
        show(simplifiedSample(), 'sample.zip');

        await click(titled('editor.actions.save'));

        expect(writeToArchive).toHaveBeenCalledWith(model());
        expect(actionUploadToLibrary.mock.calls[0].slice(0, 3)).toEqual([model().getEntryPoint().getUuid(), 'sample.zip', 'the archive']);
        expect(toast.update.mock.calls[0][1].render).toBe('toasts.editor.saved');
    });

    it('asks before replacing a pack', async () => {
        show(simplifiedSample(), 'sample.zip', [{path: 'sample.zip'}]);

        await click(titled('editor.actions.save'));
        expect(actionUploadToLibrary).not.toHaveBeenCalled();
        await answer('dialogs.shared.yes');

        expect(actionUploadToLibrary).toHaveBeenCalledTimes(1);
        expect(dialog()).toBe(null);
    });

    it('does not announce as saved a pack whose upload failed', async () => {
        // actionUploadToLibrary reports the failure itself and resolves in every case
        upload = Promise.resolve(undefined);
        show(simplifiedSample(), 'sample.zip');

        await click(titled('editor.actions.save'));

        expect(toast.update.mock.calls[0][1].render).toBe('toasts.editor.savingFailed');
    });

    it('says so when the archive cannot be written', async () => {
        writeToArchive.mockImplementation(() => Promise.reject(new Error('no')));
        show(simplifiedSample(), 'sample.zip');

        await click(titled('editor.actions.save'));

        expect(toast.update.mock.calls[0][1].type).toBe(toast.TYPE.ERROR);
        expect(actionUploadToLibrary).not.toHaveBeenCalled();
    });

    ['save', 'export'].forEach(action => it(`says what is missing, rather than ${action} a pack without an entry point`, async () => {
        show(new PackDiagramModel(), '');

        await click(titled(`editor.actions.${action}`));

        expect(writeToArchive).not.toHaveBeenCalled();
        expect(toast.error).toHaveBeenCalledWith('toasts.editor.missingEntryPoint');
    }));
});

describe('clearing', () => {

    it('asks first, and changes nothing without a yes', async () => {
        show(simplifiedSample(), 'sample.zip');
        const count = model().getNodes().length;

        await click(titled('editor.actions.clear'));
        await answer('dialogs.shared.no');

        expect(model().getNodes().length).toBe(count);
    });

    it('empties the diagram after a yes', async () => {
        show(simplifiedSample(), 'sample.zip');

        await click(titled('editor.actions.clear'));
        await answer('dialogs.shared.yes');

        expect(model().getNodes()).toEqual([]);
        expect(dialog()).toBe(null);
    });
});

describe('a stage', () => {

    it('is renamed in place', async () => {
        show(new PackDiagramModel(), '');
        drop('stage');

        await click(container.querySelector('.stage-node .editable-text'));
        change('.stage-node .editable-text-input', 'Welcome');
        act(() => { Simulate.keyUp(container.querySelector('.stage-node .editable-text-input'), {key: 'Enter'}); });

        expect(model().getNodes()[0].getName()).toBe('Welcome');
        expect(container.querySelector('.stage-node .editable-text').textContent).toBe('Welcome');
    });

    it('gets an output with its OK button', async () => {
        show(new PackDiagramModel(), '');
        drop('stage');
        expect(container.querySelector('.ok-port')).toBe(null);

        await click(titled('editor.diagram.stage.controls.ok'));

        expect(model().getNodes()[0].getControls().ok).toBe(true);
        expect(container.querySelector('.ok-port')).not.toBe(null);
    });

    it('opens in the preview once it has something to show', async () => {
        show(new PackDiagramModel(), '');
        drop('stage');
        await click(titled('editor.diagram.stage.preview'));
        expect(store.getState().viewer.show).toBe(false);

        model().getNodes()[0].setImage('data:image/png;base64,AAAA');
        await click(titled('editor.diagram.stage.preview'));

        expect(store.getState().viewer).toMatchObject({show: true, stage: model().getNodes()[0], diagram: model(), action: {node: null, index: null}});
    });

    it('refuses a file that is not a sound', async () => {
        show(new PackDiagramModel(), '');
        drop('stage');
        const input = container.querySelector('input[id^=audio-upload]');

        act(() => { Simulate.change(input, {target: {files: [new File(['x'], 'x.flac', {type: 'audio/flac'})]}}); });

        expect(toast.error).toHaveBeenCalledWith('toasts.editor.audioAssetWrongType');
        expect(model().getNodes()[0].getAudio()).toBe(null);
    });

    it('takes a sound', async () => {
        show(new PackDiagramModel(), '');
        drop('stage');
        const input = container.querySelector('input[id^=audio-upload]');

        await act(async () => {
            Simulate.change(input, {target: {files: [new File(['x'], 'x.mp3', {type: 'audio/mpeg'})]}});
            await new Promise(resolve => setTimeout(resolve, 50));
        });

        expect(model().getNodes()[0].getAudio()).toBe('data:audio/mpeg;base64,eA==');
        expect(titled('editor.diagram.stage.resetAudio')).not.toBe(null);
    });
});

/** Specifications: everything below is what the editor is meant to do, without a mouse. */
describe('with the keyboard', () => {

    const press = (element, key) => act(() => {
        Simulate.keyDown(element, {key});
        Simulate.keyUp(element, {key});
    });
    const add = async label => click(container.querySelector(`.tray [aria-label="editor.tray.${label}"]`));
    const port = (node, name) => container.querySelector(`[data-nodeid="${node.getID()}"] .${name} .pad`);

    it('nodes are added from the tray, and the first of their controls gets the focus', async () => {
        show(new PackDiagramModel(), '');

        await add('cover');
        await add('menu');

        const [cover, menu] = model().getNodes();
        expect([cover.getType(), menu.getType()]).toEqual(['cover', 'menu']);
        expect(document.activeElement.closest('[data-nodeid]').getAttribute('data-nodeid')).toBe(menu.getID());
        expect(menu.getX()).toBeGreaterThan(cover.getX());
    });

    it('two ports are linked one after the other, from either end', async () => {
        show(new PackDiagramModel(), '');
        await add('cover');
        await add('menu');
        const [cover, menu] = model().getNodes();

        press(port(menu, 'from-port'), 'Enter');
        expect(toast.info).toHaveBeenLastCalledWith('toasts.editor.link.waiting');
        press(port(cover, 'ok-port'), ' ');

        expect(toast.info).toHaveBeenLastCalledWith('toasts.editor.link.linked');
        expect(model().getLinks().length).toBe(1);
        expect(cover.onOk(model())[0].stage).toBe(menu.questionStage);
        expect(port(cover, 'ok-port').getAttribute('aria-label')).toContain('Menu node');
    });

    it('a linked output is taken back, to be linked elsewhere or left alone', async () => {
        show(new PackDiagramModel(), '');
        await add('cover');
        await add('menu');
        await add('story');
        const [cover, menu, story] = model().getNodes();
        press(port(cover, 'ok-port'), 'Enter');
        press(port(menu, 'from-port'), 'Enter');

        press(port(cover, 'ok-port'), 'Enter');
        expect(toast.info).toHaveBeenLastCalledWith('toasts.editor.link.unlinked');
        press(port(story, 'from-port'), 'Enter');
        expect(cover.onOk(model())).toEqual(story.onEnter());

        press(port(cover, 'ok-port'), 'Enter');
        press(port(cover, 'ok-port'), 'Enter');
        expect(toast.info).toHaveBeenLastCalledWith('toasts.editor.link.cancelled');
        expect(model().getLinks()).toEqual([]);
    });

    it('ports that cannot be linked are refused, as when dragging', async () => {
        show(new PackDiagramModel(), '');
        await add('menu');
        await add('story');
        const [menu, story] = model().getNodes();

        press(port(menu, 'from-port'), 'Enter');
        press(port(story, 'from-port'), 'Enter');

        expect(toast.error).toHaveBeenCalledWith('toasts.editor.link.refused');
        expect(model().getLinks()).toEqual([]);
    });

    it('a port of a node removed meanwhile is forgotten', async () => {
        show(new PackDiagramModel(), '');
        await add('cover');
        await add('menu');
        const [cover, menu] = model().getNodes();
        press(port(cover, 'ok-port'), 'Enter');
        act(() => { cover.remove(); });

        press(port(menu, 'from-port'), 'Enter');

        expect(toast.info).toHaveBeenLastCalledWith('toasts.editor.link.waiting');
        expect(model().getLinks()).toEqual([]);
    });

    it('the node that has the focus is the one selected', async () => {
        show(new PackDiagramModel(), '');
        await add('cover');
        await add('menu');
        const [cover, menu] = model().getNodes();

        press(port(cover, 'ok-port'), 'Tab');
        act(() => { Simulate.focus(port(cover, 'ok-port')); });

        expect([!!cover.isSelected(), !!menu.isSelected()]).toEqual([true, false]);
    });

    describe('the delete key', () => {

        // The library listens to the document
        const strike = (element, key) => act(() => {
            element.dispatchEvent(new KeyboardEvent('keydown', {key, keyCode: key === 'Delete' ? 46 : 8, bubbles: true}));
        });
        const selected = async () => {
            show(new PackDiagramModel(), '');
            await add('stage');
            const [node] = model().getNodes();
            act(() => {
                model().clearSelection();
                node.setSelected(true);
            });
        };

        it('removes the selection when nothing has the focus, as after a click on a node', async () => {
            for (const key of ['Delete', 'Backspace']) {
                await selected();
                strike(document.body, key);
                expect(model().getNodes()).toEqual([]);
            }
        });

        it('removes a node from its name, where only a slip would use the other key', async () => {
            await selected();
            strike(container.querySelector('.stage-node .editable-text'), 'Backspace');
            expect(model().getNodes().length).toBe(1);

            strike(container.querySelector('.stage-node .editable-text'), 'Delete');
            expect(model().getNodes()).toEqual([]);
        });

        it('leaves the node alone from a control, a field or the bar', async () => {
            await selected();
            const others = [...container.querySelectorAll('[data-nodeid] [role=button]:not(.editable-text), input, textarea, .tray [role=button], button')];
            expect(others.length).toBeGreaterThan(8);
            others.forEach(element => ['Delete', 'Backspace'].forEach(key => strike(element, key)));
            expect(model().getNodes().length).toBe(1);
        });

        it('leaves it alone behind a dialog', async () => {
            await selected();
            await click(container.querySelector('.tray .help'));
            expect(dialog()).not.toBeNull();
            strike(document.body, 'Delete');
            expect(model().getNodes().length).toBe(1);
        });
    });

    it('a name is edited, and the focus comes back to it', async () => {
        show(new PackDiagramModel(), '');
        await add('stage');
        const text = () => container.querySelector('.stage-node .editable-text');

        press(text(), 'Enter');
        change('.stage-node .editable-text-input', 'Welcome');
        press(container.querySelector('.stage-node .editable-text-input'), 'Enter');

        expect(document.activeElement).toBe(text());
        expect(text().textContent).toBe('Welcome');
    });

    it('a control is announced with its state, and toggled', async () => {
        show(new PackDiagramModel(), '');
        await add('stage');
        const ok = () => container.querySelector('[aria-label="editor.diagram.stage.controls.ok"]');
        expect(ok().getAttribute('aria-pressed')).toBe('false');

        press(ok(), ' ');

        expect(ok().getAttribute('aria-pressed')).toBe('true');
    });
});
