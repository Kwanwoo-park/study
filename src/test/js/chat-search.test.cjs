const {test} = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const {join} = require('node:path');
const vm = require('node:vm');
const script = readFileSync(join(__dirname, '../../main/resources/static/js/chat/search.js'), 'utf8');
const flush = () => new Promise(resolve => setImmediate(resolve));

function element() {
    return {
        handlers: {}, children: [], value: '',
        addEventListener(name, action) { this.handlers[name] = action; },
        append(...items) { this.children.push(...items); },
        replaceChildren() { this.children = []; },
        setAttribute() {}, removeAttribute() {}, querySelector: () => ({}),
    };
}

test('search reuses the submitted dates, retries a failed page and skips repeated messages', async () => {
    const nodes = {};
    const get = id => nodes[id] ??= element();
    const form = get('chat-search-form');
    form.elements = {query: element(), from: element(), to: element()};
    form.elements.query.value = '검색';
    form.elements.from.value = '2026-01-01';
    get('chat-search-dialog').open = true;
    get('room').value = 'joined';
    const calls = [];
    const fetch = async url => {
        calls.push(new URL(url, 'https://example.test').searchParams);
        if (calls.length === 2) return {ok: false};
        const ids = calls.length === 1 ? ['a', 'b'] : ['b', 'c'];
        return {
            ok: true,
            headers: {get: name => name === 'X-Has-Next' && calls.length === 1 ? 'true' : null},
            json: async () => ids.map(id => ({id, text: '검색'})),
        };
    };
    vm.runInNewContext(script, {document: {getElementById: get, createElement: element}, fetch, URLSearchParams, AbortController});
    const more = get('chat-search-more');
    form.handlers.submit({preventDefault() {}});
    await flush();
    assert.equal(more.hidden, false);
    form.elements.from.value = '';
    more.handlers.click();
    await flush();
    assert.equal(more.disabled, false);
    assert.equal(more.hidden, false);
    more.handlers.click();
    await flush();
    assert.deepEqual(calls.map(p => p.get('page')), ['0', '1', '1']);
    assert.ok(calls.every(p => p.get('from') === '2026-01-01' && p.get('roomId') === 'joined'));
    assert.equal(get('chat-search-results').children.length, 3);
    assert.equal(more.hidden, true);
});
