const {test} = require('node:test');
const assert = require('node:assert/strict');
const {webcrypto} = require('node:crypto');
const {readFileSync} = require('node:fs');
const {runInNewContext} = require('node:vm');
const source = readFileSync('src/main/resources/static/js/account/moves.js', 'utf8');

function open(storage, submit) {
    const window = {};
    const localStorage = {
        getItem: key => storage.get(key),
        setItem: (key, value) => storage.set(key, value),
        removeItem: key => storage.delete(key)
    };
    runInNewContext(source, {window, localStorage, crypto: webcrypto, navigator: {}, TextEncoder,
        fetch: async (_, options) => {
            await submit(JSON.parse(options.body).operationKey);
            return {ok: true, json: async () => ({result: 10})};
        }});
    return window.AccountMoves.send;
}

for (const path of ['deposit', 'tran']) {
    test(path + ' reuses a lost receipt after reload and starts fresh after confirmation', async () => {
        const stored = new Map(), ids = [];
        const details = {account: '1234567890', amount: 20000};
        if (path === 'tran') details.tranAccount = '2000000000';
        const lose = open(stored, id => { ids.push(id); throw Error('connection closed'); });
        await assert.rejects(lose('1', path, details));
        assert.equal(stored.size, 1);
        assert.doesNotMatch(JSON.stringify([...stored]), /1234567890|2000000000/);
        const retry = open(stored, id => ids.push(id));
        await retry('2', path, details);
        await retry('1', path, {...details, amount: 30000});
        assert.match((await retry('1', path, details)).message, /이전 요청 번호/);
        assert.equal((await retry('1', path, details)).message, undefined);
        assert.equal(ids[0], ids[3]);
        assert.equal(new Set(ids).size, 4);
        assert.equal(stored.size, 0);
    });
}

test('does not send if the request ID cannot be saved', async () => {
    let sent = false;
    const send = open({get() {}, set() { throw Error('quota'); }}, () => { sent = true; });
    await assert.rejects(send('1', 'deposit', {account: '123', amount: 10000}), /quota/);
    assert.equal(sent, false);
});

test('a late response cannot erase the key of a newer identical transaction', async () => {
    const stored = new Map(), ids = [];
    const details = {account: '123', amount: 10000};
    let release, started;
    const sent = new Promise(resolve => { started = resolve; });
    const delayed = open(stored, id => new Promise(resolve => {
        ids.push(id);
        release = resolve;
        started();
    }))('1', 'deposit', details);
    await sent;
    await open(stored, id => ids.push(id))('1', 'deposit', details);
    const next = open(stored, id => { ids.push(id); throw Error('connection closed'); });
    await assert.rejects(next('1', 'deposit', details));
    release();
    await delayed;
    assert.equal(ids[0], ids[1]);
    assert.notEqual(ids[1], ids[2]);
    assert.deepEqual([...stored.values()], [ids[2]]);
});
