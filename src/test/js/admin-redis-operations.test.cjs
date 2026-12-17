const {test} = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const {join} = require('node:path');
const vm = require('node:vm');
const read = file => readFileSync(join(__dirname, '../../main/resources', file), 'utf8');
const tick = () => new Promise(resolve => setImmediate(resolve));

class Element {
    dataset = {};
    listeners = {};
    attributes = {};
    children = [];
    addEventListener(type, listener) { this.listeners[type] = listener; }
    setAttribute(key, value) { this.attributes[key] = value; }
    append(...nodes) { this.children.push(...nodes); }
    prepend(...nodes) { this.children.unshift(...nodes); }
    replaceChildren(...nodes) { this.children = nodes; }
    click() { return this.listeners.click(); }
}

function setup(respond) {
    const template = read('templates/admin/redis_operations.html');
    const el = Object.fromEntries([...template.matchAll(/id="redis-([^"]+)"/g)].map(match => [match[1], new Element()]));
    el.auto.checked = true;
    const document = Object.assign(new Element(), {
        getElementById: id => el[id.slice('redis-'.length)],
        createElement: () => new Element(),
        createElementNS: () => new Element(),
    });
    const calls = [];
    let refresh;
    vm.runInNewContext(read('static/js/admin/redis-operations.js'), {
        document, window: new Element(), AbortController, setTimeout, clearTimeout,
        setInterval(callback) { refresh = callback; },
        fetch(url, options) {
            calls.push({url, options});
            return respond(calls.length);
        },
    });
    return {el, calls, document, refresh};
}

const sample = {
    sampledAt: 120000, pingMillis: 0.4,
    stats: {
        clients: 4, memory: {usedBytes: 1024, maxBytes: 0, policy: 'noeviction'},
        activity: {hits: 8, misses: 2, opsPerSecond: 4}, persistence: {aofEnabled: false},
        databases: [{index: 0, keys: 23, expires: 4}, {index: 2, keys: 10, expires: 3}],
    },
    history: [{sampledAt: 60000, usedBytes: 512, opsPerSecond: 8}, {sampledAt: 90000},
        {sampledAt: 120000, usedBytes: 1024, opsPerSecond: 4}],
};
const ok = data => ({ok: true, status: 200, json: async () => data});

test('Redis shows measured values, gaps and totals with no artificial memory cap', async () => {
    const {el, calls} = setup(() => ok(sample));
    await tick();
    assert.equal(calls[0].url, '/api/admin/redis/overview?target=SERVICE');
    assert.equal(calls[0].options.cache, 'no-store');
    assert.equal(el.status.dataset.state, 'ok');
    assert.equal(el.used.textContent, '1 KiB');
    assert.equal(el.max.textContent, '상한 미설정');
    assert.equal(el.ratio.textContent, '—');
    assert.equal(el['hit-rate'].textContent, '80%');
    assert.equal(el.keys.textContent, '33개');
    assert.equal(el.expires.textContent, '만료 설정 7개');
    assert.equal(el.databases.children[1].children[3].textContent, '7');
    const path = el['memory-chart'].children[0].children[0].attributes.d;
    assert.match(path, /^M[^L]+M/);
    assert.doesNotMatch(path, /NaN|Infinity/);
});

test('changing connection cancels the previous read and ignores a late response', async () => {
    let resolve;
    const memo = {...sample, stats: {...sample.stats, clients: 1, databases: [], activity: {hits: 0, misses: 0}}};
    const {el, calls} = setup(n => n === 1 ? new Promise(done => { resolve = done; }) : ok(memo));
    el.memo.click();
    await tick();
    resolve(ok(sample));
    await tick();
    assert.equal(calls[0].options.signal.aborted, true);
    assert.match(calls[1].url, /target=MEMO/);
    assert.equal(el.clients.textContent, '1개');
    assert.equal(el.keys.textContent, '0개');
    assert.equal(el['hit-rate'].textContent, '—');
    assert.match(el.message.textContent, /메모 자동 저장/);
});

test('failed refresh, limited INFO and expired admin access never appear as live healthy data', async () => {
    const results = [ok(sample), {status: 503}, ok({sampledAt: 123, pingMillis: 1, stats: null}), ok(sample), {status: 403}];
    const {el, calls, refresh, document} = setup(() => results.shift());
    await tick();
    document.hidden = true;
    refresh();
    assert.equal(calls.length, 1);
    document.hidden = false;
    await el.refresh.click();
    assert.match(el.message.textContent, /마지막 측정값/);
    assert.equal(el.used.textContent, '1 KiB');
    await el.refresh.click();
    assert.match(el.message.textContent, /INFO/);
    assert.equal(el.used.textContent, '—');
    await el.refresh.click();
    await el.refresh.click();
    assert.equal(el.status.textContent, '조회 제한');
    assert.equal(el.clients.textContent, '—');
    refresh();
    assert.equal(calls.length, 5);
});
