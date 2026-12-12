const {test} = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const {join} = require('node:path');
const vm = require('node:vm');
const readScript = readFileSync(join(__dirname, '../../main/resources/static/js/admin/read.js'), 'utf8');

class Element {
    constructor() {
        this.dataset = {}; this.listeners = {};
    }
    addEventListener(name, listener) {this.listeners[name] = listener;}
}

test('incident history shares each IP lookup and keeps locations readable on failure', async () => {
    const rows = [
        ['1', '192.0.2.10'],
        ['2', '192.0.2.10'],
        ['3', '192.0.2.11'],
        ['4', 'UNKNOWN'],
        ['5', '127.0.0.1'],
    ].map(([incidentId, requestIp]) => ({
        dataset: {incidentId, requestIp}, textContent: '· 지역 확인 불가',
    }));
    const requests = [];
    const script = readFileSync(join(__dirname, '../../main/resources/static/js/admin/system-incident-history.js'), 'utf8');
    const context = vm.createContext({
        document: {querySelectorAll: selector => selector.includes('[data-request-ip]') ? rows : []},
        fetch: async url => {
            requests.push(url);
            if (url.endsWith('/3/location')) throw new Error('lookup unavailable');
            return {
                ok: true,
                json: async () => ({displayName: url.endsWith('/5/location') ? '내부 네트워크' : '대한민국 · 서울'}),
            };
        },
    });
    vm.runInContext(readScript, context);
    await vm.runInContext(script, context);
    assert.deepEqual(requests, [1, 3, 5].map(id => `/api/admin/system/incidents/${id}/location`));
    assert.deepEqual(rows.map(row => row.textContent),
        ['· 대한민국 · 서울', '· 대한민국 · 서울', '· 지역 확인 불가', '· 지역 확인 불가', '· 내부 네트워크']);
});

test('incident history acknowledges one or all records and reloads the current filter and page', async () => {
    const single = new Element(), all = new Element();
    single.dataset.acknowledge = '27';
    all.dataset = {acknowledge: 'all', pendingCount: '2'};
    const requests = [], messages = [];
    let confirmAll = false, reloads = 0, ok = true;
    const context = vm.createContext({
        document: {querySelectorAll: selector => selector === 'button[data-acknowledge]' ? [single, all] : []},
        window: {confirm: () => confirmAll, alert: text => messages.push(text), location: {reload() { reloads++; }}},
        fetch: async (url, options) => {
            requests.push([url, options.method]);
            return {ok, json: async () => ok ? {result: 1} : {result: -1, message: '확인 처리 실패'}};
        },
    });
    const script = readFileSync(join(__dirname, '../../main/resources/static/js/admin/system-incident-history.js'), 'utf8');
    await vm.runInContext(script, context);
    await all.listeners.click();
    assert.equal(requests.length, 0);
    await single.listeners.click();
    assert.equal(reloads, 1);
    confirmAll = true;
    ok = false;
    await all.listeners.click();
    assert.equal(all.disabled, false);
    assert.deepEqual(messages, ['확인 처리 실패']);
    ok = true;
    await all.listeners.click();
    assert.equal(reloads, 2);
    assert.deepEqual(requests, [
        ['/api/admin/system/incidents/27/acknowledge', 'PATCH'],
        ['/api/admin/system/incidents/acknowledge-all', 'PATCH'],
        ['/api/admin/system/incidents/acknowledge-all', 'PATCH'],
    ]);
});

test('automatic admin reads wait for Retry-After and retry at most once', async () => {
    const delays = [];
    const limited = {status: 429, headers: new Map([['Retry-After', '1']])};
    const unavailable = {status: 503};
    const responses = [limited, limited, unavailable];
    const context = vm.createContext({
        fetch: async () => responses.shift(),
        setTimeout(callback, delay) { delays.push(delay); callback(); }
    });
    vm.runInContext(readScript, context);
    assert.equal(await context.fetchAdminRead('/api/admin/report'), limited);
    assert.equal(await context.fetchAdminRead('/api/admin/report'), unavailable);
    assert.deepEqual(delays, [1000]);
    assert.equal(responses.length, 0);
});
