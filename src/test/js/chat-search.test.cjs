const {test} = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const {join} = require('node:path');
const vm = require('node:vm');
const source = path => readFileSync(join(__dirname, '../../main/resources/static/js', path), 'utf8');
const pushPreference = source('core/client.js') + '\n' + source('core/ui.js') + '\n' + source('common/push-preference.js');
const script = source('chat/search.js');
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
    const window = element();
    const context = vm.createContext({window, document: {getElementById: get, createElement: element}, fetch, URLSearchParams, AbortController});
    vm.runInContext(pushPreference, context);
    vm.runInContext(script, context);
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
    const first = get('chat-search-results').children[0];
    first.remove = () => { first.removed = true; };
    window.handlers['chat:room-details-change']({detail: {action: 'DELETED_FOR_ME', id: 'a'}});
    assert.equal(first.removed, true);
});

test('room and device push toggles restore the last value when a write fails', async () => {
    for (const room of [true, false]) {
        const nodes = {};
        const get = id => nodes[id] ??= element();
        get('chat-search-form').elements = {query: element(), from: element(), to: element()};
        get('chat-search-dialog').showModal = () => {};
        get('room').value = 'a/b';
        const calls = [];
        const fetch = async (url, options) => {
            if (url === '/api/member/devices') return {ok: true, json: async () => []};
            calls.push({url, options});
            return {ok: !options.method, json: async () => ({enabled: true})};
        };
        const context = vm.createContext({window: element(), document: {getElementById: get}, fetch});
        vm.runInContext(pushPreference, context);
        vm.runInContext(room ? script : source('member/devices.js'), context);
        if (room) {
            assert.equal(calls.length, 0);
            get('chat-search-open').handlers.click();
        }
        await flush();
        const toggle = get(room ? 'chat-push-muted' : 'push-preview');
        const path = room ? '/api/mobile/push/rooms/a%2Fb/mute' : '/api/mobile/push/preview';
        assert.equal(toggle.checked, true);
        toggle.checked = false;
        const save = toggle.handlers.change();
        assert.equal(toggle.disabled, true);
        if (room) get('chat-search-open').handlers.click();
        await save;
        assert.deepEqual(calls.map(call => call.url), [path, path]);
        assert.equal(calls[0].options.cache, 'no-store');
        assert.equal(calls[1].options.method, 'PUT');
        assert.deepEqual(JSON.parse(calls[1].options.body), {enabled: false});
        assert.equal(toggle.checked, true);
        assert.equal(toggle.disabled, false);
        assert.ok(get(room ? 'chat-push-status' : 'push-preview-status').textContent);
    }
});
