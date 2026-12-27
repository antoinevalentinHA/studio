/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */


/**
 * Links two ports without dragging: activate one, then the other. The port waiting for its other end
 * is kept on the engine, which all the ports of a diagram share.
 *
 * Activating an output that is already linked takes its link away first, as dragging it would.
 *
 * Returns what happened, for the caller to say it.
 */
export const activatePort = (engine, port) => {
    const model = engine.getModel();
    const waiting = engine.portToLink;
    engine.portToLink = null;

    // The other end may have been removed since
    if (!waiting || waiting === port || !waiting.getParent() || model.getNode(waiting.getParent().getID()) !== waiting.getParent()) {
        if (waiting === port) {
            return 'cancelled';
        }
        engine.portToLink = port;
        const links = port.inbound ? [] : Object.values(port.getLinks());
        links.forEach(link => link.remove());
        return links.length > 0 ? 'unlinked' : 'waiting';
    }

    const [output, input] = waiting.inbound ? [port, waiting] : [waiting, port];
    if (output.inbound || !input.inbound || !input.canLinkToPort(output)) {
        return 'refused';
    }
    model.addLink(output.link(input));
    return 'linked';
};
