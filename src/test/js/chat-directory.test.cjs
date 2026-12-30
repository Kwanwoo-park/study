const {test} = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const vm = require('node:vm');

test('filtering and clearing the chat directory leave archived rooms hidden', () => {
    const filter = new EventTarget();
    const window = new EventTarget();
    const rows = ['하늘', '여름 Team', '여름'].map((textContent, index) => {
        const row = {
            dataset: {participants: index === 0 ? '하늘 봄 겨울 가을 다섯째' : ''},
            hidden: index === 2,
            querySelector: () => ({textContent}),
            classList: {toggle(name, value) { row.filtered = value; }}
        };
        return row;
    });
    const document = {
        getElementById: () => filter,
        querySelectorAll: () => rows,
        querySelector: () => ({})
    };
    vm.runInNewContext(readFileSync('src/main/resources/static/js/chat/list.js', 'utf8'), {window, document});

    filter.value = ' team ';
    window.dispatchEvent(new Event('pageshow'));
    assert.deepEqual(rows.map(row => row.filtered), [true, false, true]);
    filter.value = '여름';
    filter.dispatchEvent(new Event('input'));
    assert.deepEqual(rows.map(row => row.filtered), [true, false, false]);
    assert.equal(rows[2].hidden, true);
    filter.value = '다섯째';
    filter.dispatchEvent(new Event('input'));
    assert.deepEqual(rows.map(row => row.filtered), [false, true, true]);
    filter.value = '';
    filter.dispatchEvent(new Event('input'));
    assert.deepEqual(rows.map(row => row.filtered), [false, false, false]);
    assert.equal(rows[2].hidden, true);
});

test('only a room code or a same-origin room invitation can navigate to the chat', () => {
    const nodes = {};
    const get = key => nodes[key] ??= new EventTarget();
    const opened = [];
    const window = Object.assign(new EventTarget(), {
        location: {origin: 'https://example.test', assign: url => opened.push(url)}
    });
    const document = {getElementById: get, querySelectorAll: () => [], querySelector: () => ({})};
    vm.runInNewContext(readFileSync('src/main/resources/static/js/chat/list.js', 'utf8'), {window, document, URL});
    const form = get('join-chat-room');
    for (const value of ['https://other.test/chat/chatRoom?roomId=code', 'a&roomId=b', 'abc-123',
        'https://example.test/chat/chatRoom?roomId=team&other=ignored']) {
        form.elements = {invite: {value}};
        form.dispatchEvent(new Event('submit'));
    }
    assert.deepEqual(opened, ['/chat/chatRoom?roomId=abc-123', '/chat/chatRoom?roomId=team']);
});

test('the archive toggle scopes the existing room and participant search', async () => {
    const rows = ['normal', 'archive'].map(roomCode => ({
        dataset: {roomCode, participants: '하늘'}, querySelector: () => ({textContent: roomCode}),
        classList: {toggle() {}}
    }));
    const toggle = Object.assign(new EventTarget(), {
        setAttribute(k, v) { this[k] = v; }, getAttribute(k) { return this[k]; },
        classList: {toggle() {}}
    });
    const document = {
        getElementById: id => id === 'room-archive' ? toggle : null,
        querySelectorAll: () => rows
    };
    const fetch = async () => Response.json([{roomId: 'archive', placement: 'ARCHIVED'}]);
    const context = vm.createContext({document, fetch});
    vm.runInContext(readFileSync('src/main/resources/static/js/core/client.js', 'utf8'), context);
    await vm.runInContext(readFileSync('src/main/resources/static/js/chat/organize.js', 'utf8'), context);
    assert.deepEqual(rows.map(row => row.hidden), [false, true]);
    toggle.dispatchEvent(new Event('click'));
    assert.deepEqual(rows.map(row => row.hidden), [true, false]);
    toggle.dispatchEvent(new Event('click'));
    assert.deepEqual(rows.map(row => row.hidden), [false, true]);
});

test('presence heartbeats outside chat require opt-in and a visible page', async () => {
    for (const online of [false, true]) {
        const document = Object.assign(new EventTarget(), {getElementById: () => null});
        const window = new EventTarget();
        let beat;
        let requests = 0;
        const scripts = ['core/client.js', 'core/ui.js', 'chat/devices.js'].map(name =>
            readFileSync('src/main/resources/static/js/' + name, 'utf8'));
        vm.runInNewContext(scripts.join('\n'), {
            document, window, loadDeviceAlerts: async () => ({online}), useDeviceAlerts() {},
            setInterval(callback, ms) { assert.equal(ms, 45000); beat = callback; },
            async fetch() { requests++; return Response.json([{current: true, online}]); }
        });
        await new Promise(setImmediate);
        beat();
        await new Promise(setImmediate);
        document.hidden = true;
        beat();
        assert.equal(requests, online ? 2 : 0);
    }
});
