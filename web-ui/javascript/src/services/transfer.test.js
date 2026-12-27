jest.mock('./device');

const { fetchTransferState } = require('./device');
const { followTransfer, POLL_INTERVAL } = require('./transfer');

/*
 * A transfer lives on the backend. What the page may never do is wait for ever for news of it: the
 * events only reach whoever is connected at that moment, and a computer that sleeps is not.
 */
describe('followTransfer', () => {

    let channel;
    let handlers;

    const settle = async () => {
        for (let i = 0; i < 10; i++) {
            await Promise.resolve();
        }
    };
    const beforeUnload = () => {
        const event = new Event('beforeunload', { cancelable: true });
        window.dispatchEvent(event);
        return event.defaultPrevented;
    };

    beforeEach(() => {
        jest.useFakeTimers();
        jest.spyOn(console, 'log').mockImplementation(() => {});
        jest.spyOn(console, 'warn').mockImplementation(() => {});
        fetchTransferState.mockReset();
        fetchTransferState.mockResolvedValue({ done: false, known: true });
        handlers = new Map();
        channel = {
            subscribe: (address, callback) => { handlers.set(address, callback); return 'subscribed'; },
            unsubscribe: address => handlers.delete(address)
        };
    });

    afterEach(() => {
        jest.useRealTimers();
        console.log.mockRestore();
        console.warn.mockRestore();
    });

    it('learns an outcome published while the connection was down', async () => {
        const onDone = jest.fn();
        followTransfer(channel, 'tid', () => {}, onDone);
        await settle();
        expect(onDone).not.toHaveBeenCalled();

        fetchTransferState.mockResolvedValue({ done: true, known: true, success: true });
        jest.advanceTimersByTime(POLL_INTERVAL);
        await settle();

        expect(onDone).toHaveBeenCalledTimes(1);
        expect(onDone.mock.calls[0][0].success).toBe(true);
        expect(handlers.size).toBe(0);
    });

    it('goes on asking after an attempt that fails', async () => {
        const onDone = jest.fn();
        fetchTransferState.mockRejectedValueOnce(new Error('network'));
        followTransfer(channel, 'tid', () => {}, onDone);
        await settle();

        fetchTransferState.mockResolvedValue({ done: true, known: true, success: false, reason: 'card full' });
        jest.advanceTimersByTime(POLL_INTERVAL);
        await settle();

        expect(onDone.mock.calls).toEqual([[{ done: true, known: true, success: false, reason: 'card full' }]]);
    });

    it('gives up on a transfer the backend does not know: it was restarted', async () => {
        const onDone = jest.fn();
        fetchTransferState.mockResolvedValue({ done: false, known: false });
        followTransfer(channel, 'tid', () => {}, onDone);
        await settle();

        expect(onDone.mock.calls).toEqual([[{ success: false, lost: true }]]);
    });

    it('reports an outcome once, and stops asking', async () => {
        const onDone = jest.fn();
        followTransfer(channel, 'tid', () => {}, onDone);
        await settle();
        handlers.get('storyteller.transfer.tid.done')(null, { body: { success: true } });
        const asked = fetchTransferState.mock.calls.length;

        jest.advanceTimersByTime(10 * POLL_INTERVAL);
        await settle();

        expect(onDone).toHaveBeenCalledTimes(1);
        expect(fetchTransferState).toHaveBeenCalledTimes(asked);
    });

    it('asks before leaving the page as long as a transfer runs', async () => {
        const done = id => handlers.get('storyteller.transfer.' + id + '.done')(null, { body: { success: true } });
        followTransfer(channel, 'one', () => {}, () => {});
        followTransfer(channel, 'two', () => {}, () => {});
        await settle();

        done('one');
        expect(beforeUnload()).toBe(true);
        done('two');
        expect(beforeUnload()).toBe(false);
    });
});
