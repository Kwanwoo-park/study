const {test} = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const {join} = require('node:path');
const vm = require('node:vm');
const readScript = readFileSync(join(__dirname, '../../main/resources/static/js/admin/read.js'), 'utf8');

class Element {
    constructor() {
        this.children = []; this.dataset = {}; this.listeners = {}; this.innerText = '';
        this.classList = {toggle() {}};
    }
    replaceChildren(...children) {this.children = children;}
    append(...children) {this.children.push(...children);}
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
        document: {querySelectorAll: () => rows},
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

test('acknowledging incidents refreshes the pending list and all-read leaves an empty dashboard', async () => {
    const incidents = [1, 2, 3].map(id => ({id, acknowledged: id === 1, occurredAt: '2026-11-17T09:00:00',
        requestMethod: 'GET', requestPath: `/incident/${id}`, httpStatus: 500, message: 'test incident'}));
    const list = new Element(), count = new Element(), all = new Element();
    all.innerText = '전체 확인';
    const deployment = new Element();
    const elements = {'system-incident-list': list, 'incident-unacknowledged-count': count, 'incident-acknowledge-all': all,
        'admin-deployment-info': deployment};
    const context = vm.createContext({
        window: {}, console, confirm: () => true,
        alert(message) {throw new Error(message);},
        document: {getElementById: id => elements[id], createElement: () => new Element()},
        fetch: async (url, options) => {
            if (options.method === 'PATCH') {
                if (url.endsWith('/acknowledge-all')) incidents.forEach(incident => incident.acknowledged = true);
                else {
                    const id = Number(url.split('/').at(-2));
                    incidents.find(incident => incident.id === id).acknowledged = true;
                }
                return {ok: true, json: async () => ({result: 1})};
            }
            assert.equal(url, '/api/admin/system/incidents');
            const pending = incidents.filter(incident => !incident.acknowledged).reverse();
            return {ok: true, json: async () => ({result: 1, list: pending, unacknowledgedCount: pending.length,
                deployment: {commit: '123456789abcdef', startedAt: '2026-11-17T08:00:00', dirty: true}})};
        },
    });
    vm.runInContext(readScript, context);
    vm.runInContext(readFileSync(join(__dirname, '../../main/resources/static/js/admin/main.js'), 'utf8'), context);

    await context.loadSystemIncidents();
    assert.equal(list.children.length, 2);
    assert.match(deployment.textContent, /123456789abc · 빌드 당시 미커밋 변경 포함/);
    assert.match(list.children[0].children[0].children[1].innerText, /이번 기동 이후/);
    assert.equal(count.innerText, '2건 미확인');
    assert.equal(all.disabled, false);

    await list.children[0].children.at(-1).listeners.click();
    assert.equal(list.children.length, 1);
    assert.equal(list.children[0].children[1].innerText, 'GET /incident/2');
    assert.equal(count.innerText, '1건 미확인');

    await context.acknowledgeAllIncidents();
    assert.equal(list.children.length, 1);
    assert.equal(list.children[0].innerText, '미확인된 서버 장애가 없습니다.');
    assert.equal(count.innerText, '0건 미확인');
    assert.equal(all.disabled, true);
    assert.equal(all.innerText, '전체 확인');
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
