/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

/*
 * Characterization of the diagram: which links it accepts, what follows a removal or a copy, and how
 * the preview walks through it. It records the code as it is; a believed defect says KNOWN GAP.
 */

import PackDiagramModel from './PackDiagramModel';
import CoverNodeModel from './CoverNodeModel';
import StageNodeModel from './StageNodeModel';
import ActionNodeModel from './ActionNodeModel';
import MenuNodeModel from './MenuNodeModel';
import StoryNodeModel from './StoryNodeModel';

let model;

beforeEach(() => {
    model = new PackDiagramModel();
});

const add = node => {
    model.addNode(node);
    return node;
};

const link = (from, to) => {
    const created = from.link(to);
    model.addLink(created);
    return created;
};

const stage = (name, controls = []) => {
    const node = add(new StageNodeModel({name}));
    controls.forEach(control => node.setControl(control, true));
    return node;
};

const action = options => {
    const node = add(new ActionNodeModel({name: 'Action'}));
    for (let i = 0; i < options; i++) {
        node.addOption();
    }
    return node;
};

const menu = (name, options) => {
    const node = add(new MenuNodeModel({name}));
    for (let i = 0; i < options; i++) {
        node.addOption();
    }
    return node;
};

const linkCount = port => Object.keys(port.getLinks()).length;

describe('links', () => {

    it('go between a stage and an action, from an output to an input', () => {
        const [a, b, one] = [stage('a', ['ok']), stage('b', ['ok']), action(1)];

        expect(a.okPort.canLinkToPort(one.optionsIn[0])).toBe(true);
        expect(a.okPort.canLinkToPort(one.randomOptionIn)).toBe(true);
        expect(one.optionsOut[0].canLinkToPort(b.fromPort)).toBe(true);
        expect(a.okPort.canLinkToPort(b.fromPort)).toBe(false);
        expect(a.okPort.canLinkToPort(one.optionsOut[0])).toBe(false);
    });

    it('lead from a cover or a menu to a story, which counts as an action', () => {
        const cover = add(new CoverNodeModel());
        const choice = menu('m', 1);
        const story = add(new StoryNodeModel());

        expect(cover.okPort.canLinkToPort(story.fromPort)).toBe(true);
        expect(choice.optionsOut[0].canLinkToPort(story.fromPort)).toBe(true);
        expect(cover.okPort.canLinkToPort(choice.fromPort)).toBe(true);
        expect(action(1).optionsOut[0].canLinkToPort(story.fromPort)).toBe(false);
        expect(choice.optionsOut[0].canLinkToPort(choice.fromPort)).toBe(false);
    });

    it('leave an output only once, and reach an input any number of times', () => {
        const [a, b, one] = [stage('a', ['ok']), stage('b', ['ok']), action(1)];
        link(a.okPort, one.optionsIn[0]);
        link(b.okPort, one.optionsIn[0]);

        expect(linkCount(one.optionsIn[0])).toBe(2);
        expect(a.okPort.createLinkModel()).toBe(null);
        expect(one.optionsIn[0].createLinkModel()).not.toBe(null);
    });

    it('read the same drawn from either end', () => {
        const [a, one] = [stage('a', ['ok']), action(1)];

        const backwards = link(one.optionsIn[0], a.okPort);

        expect(backwards.getForwardSourcePort()).toBe(a.okPort);
        expect(backwards.getForwardTargetPort()).toBe(one.optionsIn[0]);
    });
});

describe('a stage', () => {

    it('has an OK output as long as OK or autoplay is on', () => {
        const node = stage('a', ['ok', 'autoplay']);
        const port = node.okPort;

        node.toggleControl('ok');
        expect(node.okPort).toBe(port);
        node.toggleControl('autoplay');
        expect(node.okPort).toBe(null);
    });

    it('loses its links with its outputs, and with its input when it becomes the entry point', () => {
        const [a, one] = [stage('a', ['ok', 'home']), action(1)];
        link(a.okPort, one.optionsIn[0]);
        link(a.homePort, one.optionsIn[0]);
        link(one.optionsOut[0], a.fromPort);

        a.setOk(false);
        a.setHome(false);
        a.setSquareOne(true);

        expect(model.getLinks()).toEqual([]);
        expect(a.fromPort).toBe(null);
        expect(model.getEntryPoint()).toBe(a);
        a.setSquareOne(false);
        expect(a.fromPort).not.toBe(null);
        expect(model.getEntryPoint()).toBe(undefined);
    });
});

describe('a story', () => {

    it('has outputs only for the transitions that were asked for', () => {
        const story = add(new StoryNodeModel());
        expect([story.okPort, story.homePort]).toEqual([null, null]);
        expect(story.getControls()).toEqual({wheel: false, ok: false, home: true, pause: true, autoplay: true});

        story.setCustomOkTransition(true);
        story.setCustomHomeTransition(true);
        expect(story.okPort && story.homePort).toBeTruthy();

        story.setDisableHome(true);
        expect([story.homePort, story.customHomeTransition, story.getControls().home]).toEqual([null, false, false]);
    });

    it('gets its home button back once it is enabled again', () => {
        const story = add(new StoryNodeModel());

        story.setDisableHome(true);
        story.setDisableHome(false);

        expect(story.disableHome).toBe(false);
        expect(story.getControls().home).toBe(true);
        expect(story.homePort).toBe(null);
    });
});

describe('options', () => {

    it('of an action go with their links, down to the last one', () => {
        const [a, b, two] = [stage('a', ['ok']), stage('b'), action(2)];
        link(a.okPort, two.optionsIn[0]);
        link(two.optionsOut[0], b.fromPort);

        two.removeOption(0);
        expect(two.optionsIn.length).toBe(1);
        expect(model.getLinks()).toEqual([]);

        two.removeOption(0);
        expect(two.optionsIn.length).toBe(1);
    });

    it('of a menu take the default option along', () => {
        const remaining = (count, defaultOption, removed) => {
            const node = menu('m', count);
            node.setDefaultOption(defaultOption);
            node.removeOption(removed);
            return [node.optionsStages.length, node.getDefaultOption()];
        };

        expect(remaining(3, 2, 0)).toEqual([2, 1]);
        expect(remaining(3, 0, 2)).toEqual([2, 0]);
        expect(remaining(3, 2, 2)).toEqual([2, 1]);
        expect(remaining(2, -1, 0)).toEqual([1, -1]);
        expect(remaining(1, 0, 0)).toEqual([1, 0]);
    });
});

describe('a copy', () => {

    it('is another node: its own identity, assets shared, controls its own', () => {
        const a = stage('a', ['ok']);
        a.setImage('data:,');

        const copy = a.clone({});
        copy.setControl('wheel', true);
        copy.setName('b');

        expect(copy.getUuid()).not.toBe(a.getUuid());
        expect(copy.getID()).not.toBe(a.getID());
        expect(copy.getImage()).toBe('data:,');
        expect([a.getName(), a.getControls().wheel]).toEqual(['a', false]);
        expect(copy.okPort.getName()).not.toBe(a.okPort.getName());
    });

    it('of a menu has its own options', () => {
        const m = menu('m', 2);

        const copy = m.clone({});
        copy.setOptionName(0, 'changed');

        expect(copy.optionsStages.length).toBe(2);
        expect(m.getOptionName(0)).toBe('Option #1');
        expect(copy.getUuid()).not.toBe(m.getUuid());
    });

    it('of the entry point is an ordinary stage, which something can lead to', () => {
        const a = stage('a');
        a.setSquareOne(true);

        const copy = a.clone({});

        expect(copy.isSquareOne()).toBe(false);
        expect(copy.getPorts()[copy.fromPort.getName()]).toBe(copy.fromPort);
    });
});

describe('the preview', () => {

    it('turns the wheel around the options of an action, and takes one at random', () => {
        const [a, b, two] = [stage('a'), stage('b'), action(2)];
        link(two.optionsOut[0], a.fromPort);
        link(two.optionsOut[1], b.fromPort);

        expect(two.onEnter(two.optionsIn[1])).toEqual([b, {node: two, index: 1}]);
        expect(two.onWheelRight(1)).toEqual([a, {node: two, index: 0}]);
        expect(two.onWheelLeft(0)).toEqual([b, {node: two, index: 1}]);
        expect([a, b]).toContain(two.onEnter(two.randomOptionIn)[0]);
    });

    it('stops at an option that leads nowhere', () => {
        expect(action(1).onWheelRight(0)).toEqual([]);
        expect(stage('a', ['ok']).onOk(model)).toEqual([]);
    });

    it('asks the question of a menu, offers the default option, follows the chosen one', () => {
        const [m, next] = [menu('m', 2), menu('next', 1)];
        m.setDefaultOption(1);
        link(m.optionsOut[0], next.fromPort);

        const [question] = m.onEnter(m.fromPort, model);
        expect(question.stage).toBe(m.questionStage);
        const [offered, at] = question.onOk(model);
        expect([offered.stage, at]).toEqual([m.optionsStages[1], {node: m, index: 1}]);
        const [other] = m.onWheelRight(1, model);
        expect(other.stage).toBe(m.optionsStages[0]);
        expect(other.onOk(model)[0].stage).toBe(next.questionStage);
        expect(offered.onOk(model)).toEqual([]);
    });

    it('goes home to the pack selection, or where the stage says', () => {
        const cover = add(new CoverNodeModel());
        const [a, b, one] = [stage('a', ['home']), stage('b'), action(1)];

        expect(a.onHome(model)[0]).toBe(cover);
        link(one.optionsOut[0], b.fromPort);
        link(a.homePort, one.optionsIn[0]);
        expect(a.onHome(model)[0]).toBe(b);
    });

    it('comes back from a story to what follows the cover', () => {
        const cover = add(new CoverNodeModel());
        const m = menu('m', 1);
        const story = add(new StoryNodeModel());
        link(cover.okPort, m.fromPort);

        expect(story.onOk(model)[0].stage).toBe(m.questionStage);
        expect(story.onHome(model)[0].stage).toBe(m.questionStage);
    });

    it('goes home from the option of a menu to the menu before it', () => {
        const [before, m] = [menu('before', 1), menu('m', 1)];
        link(before.optionsOut[0], m.fromPort);

        const [option] = m.onWheelRight(0, model);

        expect(option.onHome(model)[0].stage).toBe(before.questionStage);
    });
});
