const {test} = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const vm = require('node:vm');
const {withCore} = require('./chat-room-fixture.cjs');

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
    const document = Object.assign(new EventTarget(), {
        getElementById: () => filter,
        querySelectorAll: () => rows,
        querySelector: () => ({})
    });
    vm.runInContext(readFileSync('src/main/resources/static/js/chat/list.js', 'utf8'), withCore({window, document}));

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

test('returning to the directory refreshes labels and search once without resetting pins or archives', async () => {
    const filter = Object.assign(new EventTarget(), {value: '주말'});
    const title = {textContent: '원래 이름'};
    const elements = {
        '.chatname': {get textContent() { return '고정 · ' + title.textContent; }},
        '.chatname span': title, '.chat-room-size': {}, '.chat-unread-badge': {},
        '.chat-room-list-item': {classList: {toggle() {}}}, '.chat-last-message': {textContent: '기존 메시지'}
    };
    const row = {
        dataset: {roomCode: 'group', participants: '기존 멤버'}, hidden: true,
        querySelector: name => elements[name],
        classList: {toggle(key, value) { row.filtered = value; }}
    };
    const document = Object.assign(new EventTarget(), {
        getElementById: () => filter, querySelectorAll: () => [row], querySelector: () => ({})
    });
    const timers = new Set();
    const window = Object.assign(new EventTarget(), {
        setTimeout(callback) { timers.add(callback); return callback; },
        clearTimeout(callback) { timers.delete(callback); }
    });
    const requests = [];
    const fetch = async path => {
        requests.push(path);
        return Response.json({list: [{
            roomId: 'group', name: '내 별명', groupName: '주말 모임', showParticipantCount: true, participantCount: 4,
            participants: [{name: '소연'}, {name: '재민'}, {name: '다현'}], lastMessage: null, unreadCount: 0
        }]});
    };
    vm.runInContext(readFileSync('src/main/resources/static/js/chat/list.js', 'utf8'), withCore({window, document, fetch}));
    window.dispatchEvent(new Event('pageshow'));
    assert.equal(row.filtered, true);
    document.dispatchEvent(new Event('visibilitychange'));
    window.dispatchEvent(new Event('focus'));
    window.dispatchEvent(Object.assign(new Event('pageshow'), {persisted: true}));
    assert.equal(timers.size, 1);
    await [...timers][0]();
    assert.deepEqual(requests, ['/api/chat/rooms']);
    assert.equal(filter.value, '주말');
    assert.equal(row.filtered, false);
    assert.equal(row.hidden, true);
    assert.equal(elements['.chatname'].textContent, '고정 · 내 별명');
    assert.equal(elements['.chat-room-size'].textContent, '4명');
    assert.equal(elements['.chat-last-message'].textContent, '');
    assert.equal(elements['.chat-unread-badge'].hidden, true);
    filter.value = '다현';
    filter.dispatchEvent(new Event('input'));
    assert.equal(row.filtered, false);
});

test('only a room code or a same-origin room invitation can navigate to the chat', () => {
    const nodes = {};
    const get = key => nodes[key] ??= new EventTarget();
    const opened = [];
    const window = Object.assign(new EventTarget(), {
        location: {origin: 'https://example.test', assign: url => opened.push(url)}
    });
    const document = {getElementById: id => id === 'room-filter' ? null : get(id), querySelectorAll: () => [], querySelector: () => ({})};
    vm.runInNewContext(readFileSync('src/main/resources/static/js/chat/list.js', 'utf8'), {window, document, URL});
    const form = get('join-chat-room');
    for (const value of ['https://other.test/chat/chatRoom?roomId=code', 'a&roomId=b', 'abc-123',
        'https://example.test/chat/chatRoom?roomId=team&other=ignored']) {
        form.elements = {invite: {value}};
        form.dispatchEvent(new Event('submit'));
    }
    assert.deepEqual(opened, ['/chat/chatRoom?roomId=abc-123', '/chat/chatRoom?roomId=team']);
});

test('an empty title creates a group with automatic naming', async () => {
    const nodes = {};
    const get = key => nodes[key] ??= new EventTarget();
    const opened = [];
    const window = Object.assign(new EventTarget(), {location: {assign: url => opened.push(url)}});
    const document = {getElementById: id => id === 'room-filter' ? null : get(id), querySelectorAll: () => [], querySelector: () => ({})};
    const requests = [];
    const StudyClient = {async json(path, options) {
        requests.push([path, options.method]);
        return {roomId: 'group'};
    }};
    vm.runInNewContext(readFileSync('src/main/resources/static/js/chat/list.js', 'utf8'), {window, document, StudyClient});
    const form = get('create-chat-room');
    form.elements = {roomName: {value: '   '}};
    form.querySelector = () => ({});
    form.dispatchEvent(new Event('submit'));
    await new Promise(setImmediate);
    assert.deepEqual(requests, [['/api/chat/createRoom?name=', 'POST']]);
    assert.deepEqual(opened, ['/chat/chatRoom?roomId=group']);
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
    const back = new EventTarget();
    const document = {
        getElementById: id => ({'room-archive': toggle, 'room-archive-back': back})[id],
        querySelectorAll: () => rows
    };
    const fetch = async () => Response.json([{roomId: 'archive', placement: 'ARCHIVED'}]);
    const context = vm.createContext({document, fetch});
    vm.runInContext(readFileSync('src/main/resources/static/js/core/client.js', 'utf8'), context);
    await vm.runInContext(readFileSync('src/main/resources/static/js/chat/organize.js', 'utf8'), context);
    assert.deepEqual(rows.map(row => row.hidden), [false, true]);
    toggle.dispatchEvent(new Event('click'));
    assert.deepEqual(rows.map(row => row.hidden), [true, false]);
    assert.equal(back.hidden, false);
    back.dispatchEvent(new Event('click'));
    assert.equal(back.hidden, true);
    assert.equal(toggle.getAttribute('aria-pressed'), 'false');
    assert.deepEqual(rows.map(row => row.hidden), [false, true]);
});

test('only the current room notice appears in the header and opens its message', async () => {
    const script = readFileSync('src/main/resources/static/js/chat/organize.js', 'utf8');
    const rooms = [{roomId: 'one', notice: '다음 모임', noticeId: 42}, {roomId: 'two'}];
    for (const {roomId} of rooms) {
        const notice = {hidden: true};
        const elements = {room: {value: roomId}, 'chat-room-notice': notice};
        let opened;
        await vm.runInNewContext(script, {
            document: {querySelectorAll: () => [], getElementById: id => elements[id]},
            StudyClient: {getJson: async () => rooms},
            jumpToChatReference: id => { opened = id; }
        });
        assert.equal(notice.hidden, roomId !== 'one');
        if (roomId === 'one') {
            assert.equal(notice.textContent, '공지 · 다음 모임');
            notice.onclick();
            assert.equal(opened, 42);
        }
    }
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
