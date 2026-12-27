/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

/*
 * Characterization of what the editor writes and reads. These tests record the behaviour of the code
 * as it is, so that the libraries under it can be replaced: they do not say that it is right. What is
 * believed to be a defect says KNOWN GAP.
 */

import JSZip from 'jszip';

import {readFromArchive} from './reader';
import {writeToArchive} from './writer';
import {sample, simplifiedSample} from './sample';
import {provideWebCrypto} from '../testing/webCrypto';
import PackDiagramModel from '../components/diagram/models/PackDiagramModel';
import CoverNodeModel from '../components/diagram/models/CoverNodeModel';
import StageNodeModel from '../components/diagram/models/StageNodeModel';
import ActionNodeModel from '../components/diagram/models/ActionNodeModel';
import MenuNodeModel from '../components/diagram/models/MenuNodeModel';
import StoryNodeModel from '../components/diagram/models/StoryNodeModel';

const PNG = 'data:image/png;base64,iVBORw==';
const MP3 = 'data:audio/mpeg;base64,SUQz';

const uuid = digit => `${digit.repeat(8)}-0000-4000-8000-000000000000`;
/** How the nodes that exist only in the archive are named after the node of the diagram. */
const derived = (digit, end) => uuid(digit).slice(0, -12) + end;

let model;

beforeEach(() => {
    provideWebCrypto();
    jest.spyOn(console, 'log').mockImplementation(() => {});
    model = new PackDiagramModel('A pack', 3, 'About it', true, PNG);
});

afterEach(() => console.log.mockRestore());

const add = (node, x = 10, y = 20) => {
    node.setPosition(x, y);
    model.addNode(node);
    return node;
};

const link = (from, to) => model.addLink(from.link(to));

const cover = () => {
    const node = add(new CoverNodeModel({name: 'Cover', uuid: uuid('a')}), 1, 2);
    node.setImage(PNG);
    node.setAudio(MP3);
    return node;
};

const open = async blob => {
    const zip = await new JSZip().loadAsync(blob);
    return {zip, story: JSON.parse(await zip.file('story.json').async('string'))};
};

const write = async () => open(await writeToArchive(model));

const archive = (story, files = {}) => {
    const zip = new JSZip();
    zip.file('story.json', JSON.stringify(story));
    Object.keys(files).forEach(name => zip.file(name, files[name], {base64: true}));
    return zip.generateAsync({type: 'blob'});
};

const nodeNamed = (diagram, name) => diagram.getNodes().find(node => node.getName() === name);

const targetOf = port => Object.values(port.getLinks())[0].getForwardTargetPort();

/** What the user would see of a diagram: ids are technical, and differ at each reading. */
const describeDiagram = diagram => {
    const portName = port => {
        const node = port.getParent();
        const slot = ['fromPort', 'okPort', 'homePort', 'randomOptionIn'].find(key => node[key] === port)
            || ['optionsIn', 'optionsOut'].filter(key => (node[key] || []).includes(port)).map(key => `${key}[${node[key].indexOf(port)}]`)[0];
        return `${node.getType()} "${node.getName()}" ${slot}`;
    };
    return {
        title: diagram.title, version: diagram.version, description: diagram.description,
        nightModeAvailable: diagram.nightModeAvailable, thumbnail: diagram.thumbnail || null,
        nodes: diagram.getNodes().map(node => ({
            type: node.getType(), name: node.getName(), uuid: node.uuid, x: node.getX(), y: node.getY(),
            squareOne: node.squareOne, controls: node.stage && node.stage.controls,
            image: (node.stage && node.stage.image) || null, audio: (node.stage && node.stage.audio) || null,
            question: node.questionStage && node.questionStage.audio, defaultOption: node.defaultOption,
            options: node.optionsStages && node.optionsStages.map(({name, image, audio, controls}) => ({name, image, audio, controls})),
            optionCount: node.optionsOut && node.optionsOut.length,
            custom: [node.customOkTransition, node.customHomeTransition, node.disableHome]
        })).sort((a, b) => (a.name + a.uuid).localeCompare(b.name + b.uuid)),
        links: diagram.getLinks().map(l => `${portName(l.getForwardSourcePort())} -> ${portName(l.getForwardTargetPort())}`).sort()
    };
};

describe('writing', () => {

    it('describes the pack, the entry point first', async () => {
        const stage = add(new StageNodeModel({name: 'Stage', uuid: uuid('b')}));
        stage.setControl('ok', true);
        cover();

        const {story, zip} = await write();

        expect({...story, stageNodes: undefined, actionNodes: undefined}).toEqual(
            {format: 'v1', title: 'A pack', version: 3, description: 'About it', nightModeAvailable: true});
        expect(story.stageNodes.map(node => node.name)).toEqual(['Cover', 'Stage']);
        expect(story.stageNodes[0]).toMatchObject({uuid: uuid('a'), type: 'cover', squareOne: true, position: {x: 1, y: 2}});
        expect(story.stageNodes[1].squareOne).toBe(undefined);
        expect(await zip.file('thumbnail.png').async('base64')).toBe('iVBORw==');
    });

    it('names assets after their content, and stores each only once', async () => {
        cover();
        const stage = add(new StageNodeModel({name: 'Stage', uuid: uuid('b')}));
        stage.setImage(PNG);

        const {story, zip} = await write();

        const names = Object.keys(zip.files).filter(name => /^assets\/./.test(name)).sort();
        expect(names.length).toBe(2);
        expect(names.every(name => /^assets\/[0-9a-f]{40}\.(png|mp3)$/.test(name))).toBe(true);
        expect(story.stageNodes[0].image).toBe(story.stageNodes[1].image);
        expect(names).toContain('assets/' + story.stageNodes[0].audio);
    });

    it('refers to the option of an action, and to -1 for a random one', async () => {
        const first = cover();
        const action = add(new ActionNodeModel({name: 'Action'}));
        action.addOption();
        const second = action.addOption();
        const stage = add(new StageNodeModel({name: 'Stage', uuid: uuid('b')}));
        stage.setControl('ok', true);
        link(first.okPort, action.randomOptionIn);
        link(second.out, stage.fromPort);
        link(stage.okPort, second.in);

        const {story} = await write();

        expect(story.actionNodes).toEqual([{id: action.getID(), name: 'Action', position: {x: 10, y: 20}, options: [null, uuid('b')]}]);
        expect(story.stageNodes[0].okTransition).toEqual({actionNode: action.getID(), optionIndex: -1});
        expect(story.stageNodes[1].okTransition).toEqual({actionNode: action.getID(), optionIndex: 1});
        expect(story.stageNodes[1].homeTransition).toBe(null);
    });

    it('expands a menu into a question and its options', async () => {
        const first = cover();
        const menu = add(new MenuNodeModel({name: 'Menu', uuid: uuid('c')}));
        menu.addOption();
        menu.addOption();
        menu.setDefaultOption(1);
        menu.setQuestionAudio(MP3);
        link(first.okPort, menu.fromPort);

        const {story} = await write();

        const question = derived('c', '222222222222');
        const options = derived('c', '333333333333');
        expect(story.actionNodes).toEqual([
            {id: derived('c', '111111111111'), type: 'menu.questionaction', groupId: uuid('c'), name: 'Menu.questionaction', position: {x: 10, y: 20}, options: [question]},
            {id: options, type: 'menu.optionsaction', groupId: uuid('c'), name: 'Menu.optionsaction', options: [derived('c', '444444440000'), derived('c', '444444440001')]}
        ]);
        expect(story.stageNodes.slice(1).map(({uuid, type, okTransition}) => ({uuid, type, okTransition}))).toEqual([
            {uuid: question, type: 'menu.questionstage', okTransition: {actionNode: options, optionIndex: 1}},
            {uuid: derived('c', '444444440000'), type: 'menu.optionstage', okTransition: null},
            {uuid: derived('c', '444444440001'), type: 'menu.optionstage', okTransition: null}
        ]);
        expect(story.stageNodes[0].okTransition).toEqual({actionNode: derived('c', '111111111111'), optionIndex: 0});
    });

    it('sends a story back to the first node after the cover, unless told otherwise', async () => {
        const first = cover();
        const action = add(new ActionNodeModel({name: 'Action'}));
        const option = action.addOption();
        link(first.okPort, option.in);
        const story = add(new StoryNodeModel({name: 'Story', uuid: uuid('d')}));
        const silent = add(new StoryNodeModel({name: 'No home', uuid: uuid('e')}));
        silent.setDisableHome(true);

        const written = (await write()).story;

        const back = {actionNode: action.getID(), optionIndex: 0};
        const stage = name => written.stageNodes.find(node => node.name === name);
        expect(stage('Story')).toMatchObject({okTransition: back, homeTransition: back, position: null, groupId: uuid('d')});
        expect(stage('No home')).toMatchObject({okTransition: back, homeTransition: null});
        expect(written.actionNodes.find(node => node.groupId === uuid('d'))).toEqual({
            id: derived('d', '555555555555'), type: 'story.storyaction', groupId: uuid('d'), name: 'Story.storyaction',
            position: {x: 10, y: 20}, options: [uuid('d')]});
        expect(story.okPort).toBe(null);
    });

    it('sends the home button of a menu back to the menu before it', async () => {
        const first = cover();
        const before = add(new MenuNodeModel({name: 'Before', uuid: uuid('c')}));
        before.addOption();
        const menu = add(new MenuNodeModel({name: 'Menu', uuid: uuid('d')}));
        menu.addOption();
        link(first.okPort, before.fromPort);
        link(before.optionsOut[0], menu.fromPort);

        const {story} = await write();

        expect(story.stageNodes.find(node => node.uuid === derived('d', '444444440000')).homeTransition)
            .toEqual({actionNode: derived('c', '111111111111'), optionIndex: 0});
        expect(story.stageNodes.find(node => node.uuid === derived('c', '444444440000')).homeTransition).toBe(null);
    });

    it('sends the home button of a menu reached from a stage back to that stage', async () => {
        const first = cover();
        const action = add(new ActionNodeModel({name: 'Action'}));
        const option = action.addOption();
        const stage = add(new StageNodeModel({name: 'Stage', uuid: uuid('b')}));
        stage.setControl('ok', true);
        const menu = add(new MenuNodeModel({name: 'Menu', uuid: uuid('c')}));
        menu.addOption();
        link(first.okPort, option.in);
        link(option.out, stage.fromPort);
        link(stage.okPort, menu.fromPort);

        const {story} = await write();

        expect(story.stageNodes.find(node => node.type === 'menu.optionstage').homeTransition)
            .toEqual({actionNode: action.getID(), optionIndex: 0});
    });

    it('a version that is not a number is written as null, which the editor must therefore prevent', async () => {
        cover();
        model.version = parseInt('');

        expect((await write()).story.version).toBe(null);
    });

    it('fails without an entry point', async () => {
        await expect(writeToArchive(model)).rejects.toThrow(TypeError);
    });
});

describe('reading back what was written', () => {

    [['the simplified sample', simplifiedSample], ['the sample', sample]].forEach(([name, build]) => {
        it(`gives ${name} back`, async () => {
            const before = build();

            const after = await readFromArchive(await writeToArchive(before));

            expect(describeDiagram(after)).toEqual(describeDiagram(before));
        });

        it(`writes ${name} the same the second time`, async () => {
            const once = await open(await writeToArchive(build()));
            const twice = await open(await writeToArchive(await readFromArchive(await archiveOf(once))));

            // Actions are named after ids that differ at each reading, nodes may come in another order
            expect(normalized(twice.story)).toEqual(normalized(once.story));
            expect(Object.keys(twice.zip.files).sort()).toEqual(Object.keys(once.zip.files).sort());
        });
    });

    const archiveOf = ({zip}) => zip.generateAsync({type: 'blob'});

    const normalized = story => {
        const names = {};
        story.actionNodes.filter(node => !node.type).forEach(node => { names[node.id] = 'action ' + node.name; });
        const text = Object.keys(names).reduce((json, id) => json.split(id).join(names[id]), JSON.stringify(story));
        const read = JSON.parse(text);
        const byId = (a, b) => (a.uuid || a.id).localeCompare(b.uuid || b.id);
        return {...read, stageNodes: read.stageNodes.sort(byId), actionNodes: read.actionNodes.sort(byId)};
    };

    it('keeps the transitions chosen for a story', async () => {
        const first = cover();
        const menu = add(new MenuNodeModel({name: 'Menu', uuid: uuid('c')}));
        menu.addOption();
        const other = add(new MenuNodeModel({name: 'Other', uuid: uuid('d')}));
        other.addOption();
        const story = add(new StoryNodeModel({name: 'Story', uuid: uuid('e')}));
        story.setCustomOkTransition(true);
        story.setCustomHomeTransition(true);
        link(first.okPort, menu.fromPort);
        link(menu.optionsOut[0], story.fromPort);
        link(story.okPort, other.fromPort);
        link(story.homePort, other.fromPort);

        const after = nodeNamed(await readFromArchive(await writeToArchive(model)), 'Story');

        expect(targetOf(after.okPort).getParent().getName()).toBe('Other');
        expect(targetOf(after.homePort).getParent().getName()).toBe('Other');
    });

    it('keeps the option chosen after a story, in the first action of the pack too', async () => {
        const first = cover();
        const action = add(new ActionNodeModel({name: 'Action'}));
        const one = action.addOption();
        const two = action.addOption();
        const story = add(new StoryNodeModel({name: 'Story', uuid: uuid('e')}));
        story.setCustomOkTransition(true);
        link(first.okPort, one.in);
        link(story.okPort, two.in);

        const blob = await writeToArchive(model);
        expect((await open(blob)).story.stageNodes.find(node => node.name === 'Story').okTransition.optionIndex).toBe(1);
        const after = nodeNamed(await readFromArchive(blob), 'Story');

        const target = targetOf(after.okPort);
        expect(target.getParent().optionsIn.indexOf(target)).toBe(1);
    });
});

describe('reading an archive', () => {

    const stage = (id, more = {}) => ({
        uuid: uuid(id), name: 'Stage ' + id, image: null, audio: null, okTransition: null, homeTransition: null,
        controlSettings: {wheel: false, ok: true, home: false, pause: false, autoplay: false}, ...more
    });

    const pack = more => ({format: 'v1', title: 'T', version: 1, stageNodes: [], actionNodes: [], ...more});

    it('takes nodes without a type for stages and actions, and lays them out when they have no position', async () => {
        const blob = await archive(pack({
            stageNodes: [stage('a', {squareOne: true, okTransition: {actionNode: 'x', optionIndex: 0}}), stage('b')],
            actionNodes: [{id: 'x', options: [uuid('b')]}]
        }));

        const read = await readFromArchive(blob);

        expect(read.getNodes().map(node => node.getType()).sort()).toEqual(['action', 'stage', 'stage']);
        expect(read.getEntryPoint().getUuid()).toBe(uuid('a'));
        expect(nodeNamed(read, 'Stage b').getX()).toBeGreaterThan(nodeNamed(read, 'Stage a').getX());
        expect([read.description, read.nightModeAvailable, read.thumbnail]).toEqual(['', false, null]);
    });

    it('ignores a home transition when the home button is disabled', async () => {
        const read = await readFromArchive(await archive(pack({
            stageNodes: [stage('a', {squareOne: true}), stage('b', {homeTransition: {actionNode: 'x', optionIndex: 0}})],
            actionNodes: [{id: 'x', options: [uuid('b')]}]
        })));

        expect(nodeNamed(read, 'Stage b').homePort).toBeFalsy();
    });

    it('ignores an OK transition that neither a button nor autoplay can follow', async () => {
        const read = await readFromArchive(await archive(pack({
            stageNodes: [stage('a', {squareOne: true}), stage('b', {
                okTransition: {actionNode: 'x', optionIndex: 0},
                controlSettings: {wheel: false, ok: false, home: false, pause: false, autoplay: false}
            })],
            actionNodes: [{id: 'x', options: [uuid('b')]}]
        })));

        expect(nodeNamed(read, 'Stage b').okPort).toBeFalsy();
    });

    it('recognizes assets by their extension', async () => {
        const read = async image => (await readFromArchive(await archive(
            pack({stageNodes: [stage('a', {squareOne: true, image})]}), {['assets/' + image]: 'AAAA'}))).getEntryPoint().getImage();

        expect(await read('x.JPEG')).toBe('data:image/jpeg;base64,AAAA');
        expect(await read('x.bmp')).toBe('data:image/bmp;base64,AAAA');
        expect(await read('x')).toBe('data:application/octet-stream;base64,AAAA');
    });

    it('rejects a file that is not a zip', async () => {
        await expect(readFromArchive(new Blob(['not a zip']))).rejects.toThrow();
    });

    it('rejects a zip that is not a pack, an asset that is missing, a transition to nowhere', async () => {
        const other = new JSZip();
        other.file('readme.txt', 'hello');

        await expect(readFromArchive(await other.generateAsync({type: 'blob'}))).rejects.toThrow();
        await expect(readFromArchive(await archive(pack({stageNodes: [stage('a', {squareOne: true, image: 'gone.png'})]})))).rejects.toThrow();
        await expect(readFromArchive(await archive(pack({
            stageNodes: [stage('a', {squareOne: true, okTransition: {actionNode: 'nowhere', optionIndex: 0}})]
        })))).rejects.toThrow();
    });

    it('KNOWN GAP: rejects an action that leads back to the entry point', async () => {
        // A node made the entry point has no incoming port, and the pack cannot be opened at all
        await expect(readFromArchive(await archive(pack({
            stageNodes: [stage('a', {squareOne: true, okTransition: {actionNode: 'x', optionIndex: 0}}), stage('b')],
            actionNodes: [{id: 'x', options: [uuid('b'), uuid('a')]}]
        })))).rejects.toThrow();
    });

    it('opens a pack with a story, when nothing follows the cover', async () => {
        cover();
        add(new StoryNodeModel({name: 'Story', uuid: uuid('e')}));

        const story = nodeNamed(await readFromArchive(await writeToArchive(model)), 'Story');

        expect([story.customOkTransition, story.customHomeTransition, story.disableHome]).toEqual([false, false, false]);
    });
});
