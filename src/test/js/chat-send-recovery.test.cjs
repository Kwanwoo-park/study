const {test} = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const {join} = require('node:path');
const vm = require('node:vm');

const scripts = ['../core/client.js', '../common/read.js', 'message-view.js', 'sender.js', 'chat.js'].map(file =>
    readFileSync(join(__dirname, '../../main/resources/static/js/chat', file), 'utf8'));

const accepted = {ok: true, json: async () => ({result: 1})};

function setup(fetch) {
    const nodes = new Map();
    function getElementById(id) {
        if (!nodes.has(id)) nodes.set(id, {value: '', listeners: {}, dataset: {}, append() {}, setAttribute() {},
            addEventListener(name, handler) { this.listeners[name] = handler; }});
        return nodes.get(id);
    }
    getElementById('room').value = 'room-1';
    getElementById('email').value = 'sender@example.test';
    const messages = [];
    const timers = new Map();
    const socket = {connected: true, heartbeat: {}, connect() {}, send: (_, headers, body) => messages.push(JSON.parse(body))};
    const context = vm.createContext({
        document: {getElementById, createElement: () => getElementById('stub'), body: getElementById('body'),
            addEventListener() {}, querySelector: selector => getElementById(selector.replace(/^#/, ''))},
        fetch, URLSearchParams, crypto: {randomUUID: () => 'd52238ca-8cbd-4c06-b8cf-7c61f502e204'}, console,
        addEventListener() {}, SockJS: function () {}, Stomp: {over: () => socket},
        setTimeout: callback => { const id = Symbol(); timers.set(id, callback); return id; },
        clearTimeout: id => timers.delete(id)
    });
    context.window = context;
    for (const script of scripts) vm.runInContext(script, context);
    return {
        context, messages, timers,
        input: getElementById('chat'),
        retry: getElementById('chat-send-retry'),
        status: getElementById('chat-send-status'),
        runTimer: () => timers.values().next().value()
    };
}

test('leaving warns about last-member deletion and cancellation keeps the room intact', async () => {
    const changes = [];
    const app = setup(async (url, options) => {
        changes.push([url, options.method]);
        return accepted;
    });
    app.context.location = {replace: path => changes.push(path)};
    app.context.confirm = question => {
        assert.match(question, /마지막 참여자.*메시지.*첨부 사진.*삭제/);
        return false;
    };
    await app.context.quit();
    assert.deepEqual(changes, []);
    app.context.confirm = () => true;
    await app.context.quit();
    assert.deepEqual(changes, [['/api/chat/rooms/room-1/membership', 'DELETE'], '/chat/chatList']);
});

test('a missing storage receipt enables retry with the original ID, without checking the text again', async () => {
    const checks = [];
    const app = setup(async (path, options) => {
        if (path.includes('/receipt?')) return {ok: false, status: 404};
        assert.equal(path, '/api/chat/message/check');
        checks.push(JSON.parse(options.body).message);
        return accepted;
    });
    app.input.value = '연결 확인 & 재시도';
    await app.context.sendMsg();
    assert.equal(app.retry.hidden, true);
    assert.deepEqual(checks, ['연결 확인 & 재시도']);
    await app.runTimer();
    assert.equal(app.retry.hidden, false);
    app.retry.listeners.click();
    assert.equal(checks.length, 1);
    assert.equal(app.messages.length, 2);
    assert.deepEqual(app.messages[0], app.messages[1]);
    app.context.trackRenderedMessage({id: app.messages[0].id, email: 'sender@example.test',
        registerTime: '2026-11-20T10:00:00'});
    assert.equal(app.status.textContent, '');
    assert.equal(app.retry.hidden, true);
});

test('a late receipt failure cannot replace the current retry status', async () => {
    const receipt = Promise.withResolvers();
    const app = setup(path => path.includes('/receipt?') ? receipt.promise : accepted);
    app.input.value = '다시 보내기';
    await app.context.sendMsg();
    const sending = app.status.textContent;
    assert.ok(sending);
    const firstCheck = app.runTimer();
    vm.runInContext("sender.rateLimited('잠시 후 다시 시도')", app.context);
    app.retry.listeners.click();
    receipt.resolve({ok: false});
    await firstCheck;

    assert.equal(app.messages.length, 2);
    assert.equal(app.status.textContent, sending);
    assert.equal(app.retry.hidden, true);
    assert.equal(app.timers.size, 1);
});

test('a pending text check sends once and preserves edits made while waiting', async t => {
    const pending = Promise.withResolvers();
    const check = t.mock.fn(() => pending.promise);
    const app = setup(check);
    app.input.value = '첫 번째';
    const sending = app.context.sendMsg();
    app.input.value = '편집 중';
    const repeated = app.context.sendMsg();

    assert.equal(check.mock.callCount(), 1);
    pending.resolve(accepted);
    await Promise.all([sending, repeated]);
    assert.deepEqual(app.messages.map(item => item.message), ['첫 번째']);
    assert.equal(app.input.value, '편집 중');
});

test('history retries a short 429 once and ignores duplicate scroll requests during the wait', async () => {
    const paths = [];
    const app = setup(async path => {
        paths.push(path);
        if (paths.length === 2) return {status: 429, headers: new Map([['Retry-After', '1']])};
        return {ok: true, json: async () => ({result: 1, message: [], nextCursor: paths.length === 1 ? 2 : 0})};
    });
    vm.runInContext('messageView.refresh = () => {}', app.context);
    await app.context.loadHistory();
    const loading = app.context.loadHistory({previous: true});
    await app.context.loadHistory({previous: true});
    await new Promise(setImmediate);
    assert.equal(paths.length, 2);
    assert.equal(app.timers.size, 1);
    app.runTimer();
    await loading;
    await app.context.loadHistory({previous: true});
    assert.deepEqual(paths, [
        '/api/chat/load?roomId=room-1&cursor=0&limit=10',
        '/api/chat/previous/load?roomId=room-1&cursor=1&limit=10',
        '/api/chat/previous/load?roomId=room-1&cursor=1&limit=10',
    ]);
});

test('late history pages cannot restore links edited or deleted while loading', async () => {
    const response = Promise.withResolvers();
    const app = setup(() => response.promise);
    const rows = [];
    app.context.document.querySelector('.list-group-flush').prepend = row => rows.push(row);
    Object.assign(vm.runInContext('messageView', app.context), {
        applyEvent() {}, refresh() {}, createRow: data => data,
    });
    const event = change => app.context.onMessageReceived({body: JSON.stringify(change)});
    const item = id => ({id, type: 'TALK', message: 'https://example.test/old', updateTime: '2027-01-02T10:00:00'});
    const initial = app.context.loadHistory();
    event({id: 'current', action: 'UPDATED', message: '링크 삭제', updateTime: '2027-01-02T10:01:00'});
    response.resolve(Response.json({result: 10, message: [item('current')], img: {}, nextCursor: 1}));
    await initial;
    assert.equal(rows[0].message, '링크 삭제');
    assert.equal(rows[0].edited, true);

    const earlier = Promise.withResolvers();
    app.context.fetch = () => earlier.promise;
    const previous = app.context.loadHistory({previous: true});
    event({id: 'older', action: 'DELETED_FOR_ALL', deletedByAdmin: true});
    event({id: 'older', action: 'UPDATED', message: 'https://example.test/another'});
    event({id: 'latest', action: 'UPDATED', message: 'https://example.test/outdated', updateTime: '2027-01-02T09:59:00'});
    earlier.resolve(Response.json({result: 10, message: [item('older'), item('latest')], img: {}}));
    await previous;
    assert.equal(rows[1].status, 'DELETED_FOR_ALL');
    assert.equal(rows[1].deletedByAdmin, true);
    assert.equal(rows[2].message, item('latest').message);
});

test('reconnect refreshes each page of messages without rendering duplicates', async () => {
    const requests = [];
    const first = {id: 'a', registerTime: '2026-11-20T10:00:01'};
    const second = {id: 'b', registerTime: '2026-11-20T10:00:02'};
    const app = setup(async path => {
        requests.push(path);
        const data = requests.length === 1 ? {message: [first], img: {}, hasMore: true}
            : {message: [first, second], img: {}, hasMore: false};
        return {ok: true, json: async () => data};
    });
    const rendered = [];
    const refreshed = [];
    app.context.insertChatMessage = (_, item) => rendered.push(item.id);
    vm.runInContext('messageView', app.context).refresh = () => refreshed.push([...rendered]);
    await app.context.recoverMessages('last-seen');
    assert.deepEqual(requests, [
        '/api/chat/missed?roomId=room-1&after=last-seen',
        '/api/chat/missed?roomId=room-1&after=a',
    ]);
    assert.deepEqual(rendered, ['a', 'b']);
    assert.deepEqual(refreshed, [['a'], ['a', 'b']]);
});

test('chat and call signals share a send window and reopen one slot at its deadline', () => {
    const app = setup();
    app.context.clock = 100_000;
    vm.runInContext('Date.now = () => clock', app.context);
    function send(i) {
        return app.context.sendChatFrame(i % 2 ? '/api/audio/signal' : '/api/chat/message/send', {id: i});
    }
    for (let batch = 0; batch < 24; batch++) {
        for (let i = 0; i < 5; i++) assert.equal(send(5 * batch + i), 0);
        assert.ok(send(120) >= 1010);
        app.context.clock += 1010;
    }
    assert.equal(app.messages.length, 120);
    const wait = send(120);
    assert.ok(wait > 30000);
    app.context.clock += wait;
    assert.equal(send(120), 0);
    assert.equal(app.messages.length, 121);
});

test('a full call pauses read receipts until the existing chat is visible at the latest message', async () => {
    const through = [];
    const app = setup(async path => {
        if (path === '/api/chat/message/check') return accepted;
        through.push(new URL(path, 'https://example.test').searchParams.get('through'));
        return accepted;
    });
    const {document, callChat} = app.context;
    document.body.style = {removeProperty() {}};
    const history = document.querySelector('.container');
    Object.assign(history, {scrollTop: 400, clientHeight: 200, scrollHeight: 600});
    const toggle = document.getElementById('audio-call-chat');
    document.getElementById('new-message-notice').classList = {add() {}};
    app.context.insertChatMessage = () => {};
    vm.runInContext('messageView.refresh = () => {}; messageView.isMine = () => false', app.context);
    app.context.trackRenderedMessage({id: 'a', registerTime: '1'});
    app.context.refreshPresence();
    app.input.value = '통화 중에도 전송';
    callChat.show();
    app.context.fnDraw({id: 'b', registerTime: '2'});
    app.context.refreshPresence();
    assert.deepEqual(through, ['a', null, null]);
    assert.equal(toggle.textContent, '새 메시지 보기');
    callChat.toggle();
    assert.equal(through.at(-1), 'b');
    assert.equal(toggle.textContent, '통화 크게');
    await app.context.sendMsg();
    assert.deepEqual(app.messages.map(message => message.message), ['통화 중에도 전송']);
    app.input.value = '작성 중';
    history.scrollTop = 40;
    callChat.toggle();
    callChat.toggle();
    callChat.show(); // A later call status update must not cover the open chat.
    assert.equal(document.body.dataset.callView, 'chat');
    assert.equal(through.at(-1), null);
    callChat.close();
    assert.equal(document.body.dataset.callView, undefined);
    assert.equal(history.scrollTop, 40);
    assert.equal(app.input.value, '작성 중');
});
