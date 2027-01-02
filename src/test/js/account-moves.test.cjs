const {test} = require('node:test');
const assert = require('node:assert/strict');
const {webcrypto} = require('node:crypto');
const {readFileSync} = require('node:fs');
const {runInNewContext} = require('node:vm');
const client = readFileSync('src/main/resources/static/js/core/client.js', 'utf8') + '\n';
const moves = client + readFileSync('src/main/resources/static/js/account/moves.js', 'utf8');
const page = client + ['cards', 'page'].map(name =>
    readFileSync('src/main/resources/static/js/account/' + name + '.js', 'utf8')).join('\n');

function open(storage, submit) {
    const window = {};
    const localStorage = {
        getItem: key => storage.get(key),
        setItem: (key, value) => storage.set(key, value),
        removeItem: key => storage.delete(key)
    };
    runInNewContext(moves, {window, localStorage, crypto: webcrypto, navigator: {}, TextEncoder,
        fetch: async (url, options) => {
            assert.equal(options.credentials, 'include');
            assert.match(options.headers['Content-Type'], /^application\/json/);
            await submit(JSON.parse(options.body).operationKey, url, options.method);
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

test('a receipt lookup never reserves a fresh key and only replays an exact pending transfer', async () => {
    const storage = new Map(), ids = [];
    const details = {account: '123', tranAccount: '456', amount: 10000};
    const lookup = {...details, receiptOnly: true};
    const send = open(storage, (id, url, method) => {
        assert.equal(url, '/api/account/tran/receipt');
        assert.equal(method, 'POST');
        ids.push(id);
    });
    assert.equal((await send('1', 'tran', lookup)).result, -1);
    assert.equal(storage.size, 0);
    const lose = open(storage, id => { ids.push(id); throw Error('lost'); });
    await assert.rejects(lose('1', 'tran', details));
    assert.equal((await send('2', 'tran', lookup)).result, -1);
    assert.equal((await send('1', 'tran', {...lookup, amount: 20000})).result, -1);
    assert.equal((await send('1', 'tran', lookup)).result, 10);
    assert.equal(ids.length, 2);
    assert.equal(ids[0], ids[1]);
    assert.equal(storage.size, 0);
});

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

test('the account page shares a submission lock and refreshes only confirmed transfers and deposits', async () => {
    const fields = {};
    const field = id => fields[id] ??= {
        value: '', classList: {toggle() {}},
        addEventListener(event, listener) { this[event] = listener; },
    };
    const moves = [], refreshes = [], alerts = [];
    let finish;
    const window = {
        AccountFormat: {formatAccountNumber: String, formatAmount: String}, addEventListener() {},
        confirm: () => false,
        AccountMoves: {send(owner, path, details) {
            moves.push([owner, path, {...details}]);
            if (moves.length === 1) return new Promise(resolve => { finish = resolve; });
            return {result: 10};
        }},
    };
    runInNewContext(page, {
        window, alert: message => alerts.push(message),
        document: {getElementById: field, querySelector: () => ({dataset: {owner: '7'}})},
        fetch: async url => {
            refreshes.push(url);
            return {json: async () => ({result: 1, list: []})};
        },
    });
    const submit = action => field('accountPageBody').click({
        target: {closest: () => ({dataset: {action, account: '123'}})},
    });
    field('transferAccount123').value = '45-67';
    field('transferAmount123').value = '20000';
    field('depositAmount123').value = '10000';
    await submit('transfer-submit');
    await submit('deposit-submit');
    assert.equal(moves.length, 0);
    window.confirm = text => {
        assert.match(text, /123/);
        assert.match(text, /4567[\s\S]*20000원|10000원/);
        return true;
    };
    const pending = submit('transfer-submit');
    await submit('deposit-submit');
    assert.deepEqual(moves, [['7', 'tran', {account: '123', tranAccount: '4567', amount: 20000}]]);
    finish({result: -1, message: '잔액 부족'});
    await pending;
    assert.deepEqual(refreshes, []);
    await submit('deposit-submit');
    await submit('transfer-submit');
    assert.deepEqual(moves[1], ['7', 'deposit', {account: '123', amount: 10000}]);
    assert.deepEqual(moves[2], moves[0]);
    assert.deepEqual(refreshes, ['/api/account/list', '/api/account/list']);
    assert.deepEqual(alerts, ['잔액 부족', '입금 결과 메시지가 없습니다', '거래 결과 메시지가 없습니다']);
});

test('own account management trims names and deletes only empty checking or terminated accounts', async () => {
    const list = [
        {account: '1', accountStatus: 'ACTIVE', accountType: 'DEPOSIT_WITHDRAWAL', amount: 0},
        {account: '2', accountStatus: 'ACTIVE', accountType: 'DEPOSIT_WITHDRAWAL', amount: 10000},
        {account: '3', accountStatus: 'ACTIVE', accountType: 'TIME_DEPOSIT', amount: 0},
        {account: '4', accountStatus: 'TERMINATED', accountType: 'TIME_DEPOSIT', amount: 0}
    ];
    const fields = {}, requests = [];
    const element = () => ({
        value: '', classList: {toggle() {}}, children: [],
        addEventListener(event, listener) { this[event] = listener; },
        append(child) { this.children.push(child); },
        replaceChildren(...children) { this.children = children; }
    });
    const window = {
        AccountFormat: {formatAccountNumber: String, formatAmount: String, escapeHtml: String},
        addEventListener(event, listener) { this[event] = listener; },
        prompt: () => '  저축  ', confirm: () => true,
    };
    runInNewContext(page, {
        window, alert: assert.fail,
        document: {getElementById: id => fields[id] ??= element(), createElement: element, querySelector: () => ({dataset: {}})},
        fetch: async (path, options) => {
            assert.equal(options.credentials, 'include');
            if (options.method) {
                assert.equal(options.redirect, 'error');
                requests.push([options.method, path, options.body]);
            }
            return {ok: true, json: async () => ({result: 10, list})};
        },
    });
    await window.load();
    const rows = fields.accountPageBody.children[0].children;
    assert.deepEqual(rows.map(row => row.innerHTML.includes('data-action="delete"')), [true, false, false, true]);
    const submit = (action, account) => fields.accountPageBody.click({target: {closest: () => ({dataset: {action, account}})}});
    await submit('rename', '2');
    await submit('delete', '2');
    await submit('delete', '3');
    await submit('delete', '1');
    assert.deepEqual(requests, [
        ['PATCH', '/api/account/change/name', JSON.stringify({account: '2', name: '저축'})],
        ['DELETE', '/api/account/delete?account=1', undefined]
    ]);
});
