const {test} = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const {join} = require('node:path');
const vm = require('node:vm');

const flush = () => new Promise(setImmediate);

function setup({stubCount = true, titleOnly = false} = {}) {
    const hidden = new Set();
    const events = {}, streams = [];
    const timers = new Map();
    function tick(delay) {
        const next = [...timers.entries()].find(([, task]) => task.delay === delay);
        assert.ok(next, 'expected a timer for ' + delay + 'ms');
        timers.delete(next[0]);
        return next[1].callback();
    }
    const banner = {dataset: {}, classList: {add: value => hidden.add(value)}};
    const context = vm.createContext({
        document: {body: {}, addEventListener() {}, querySelector() {return null;}, getElementById: id => id === 'notification-banner' ? banner : null},
        EventSource: class {
            constructor(url) { this.url = url; streams.push(this); }
            addEventListener(name, handler) { events[name] = handler; }
            close() { this.closed = true; }
        },
        window: {}, localStorage: {getItem() {return null;}}, console,
        setTimeout(callback, delay) {
            const id = Symbol();
            timers.set(id, {callback, delay});
            return id;
        },
        clearTimeout: id => timers.delete(id),
    });
    const scripts = titleOnly ? ['read.js', 'common.js'] : ['read.js', 'ringtone.js', 'call-alerts.js', 'common.js'];
    if (titleOnly) context.document.currentScript = {hasAttribute: name => name === 'data-title-only'};
    for (const name of scripts) {
        vm.runInContext(readFileSync(join(__dirname, '../../main/resources/static/js/common', name), 'utf8'), context);
    }
    if (stubCount) vm.runInContext('fnUpdateUnreadDot = async () => {};', context);
    if (!titleOnly) vm.runInContext('callAlerts.restore = async () => {};', context);
    return {context, banner, hidden, timers, tick, events, streams, run: code => vm.runInContext(code, context)};
}

test('the tab title and navigation badge share one unread count and preserve the page title', () => {
    const {context} = setup();
    const icon = {classList: {toggle() {}}, setAttribute(key, value) { this[key] = value; }};
    const badge = {setAttribute() {}};
    context.document.getElementById = id => id === 'notification-nav-icon' ? icon : badge;
    const title = '(2026) 게시글 · Kwanwoo Study';
    context.document.title = title;
    for (const [count, label] of [[3, '3'], [99, '99'], [105, '99+'], [0, '']]) {
        context.fnSetUnreadDot(count);
        assert.equal(context.document.title, label ? '(' + label + ') ' + title : title);
        assert.equal(badge.textContent, label);
        assert.equal(icon['aria-label'], count ? '미확인 알림 ' + count + '개' : '미확인 알림 없음');
    }
});

test('standalone views refresh the tab on receipt and read without mounting alerts or opening pages', async () => {
    const {context, timers, tick, events} = setup({stubCount:false, titleOnly:true});
    context.document.title = '채팅방';
    let count = 2;
    context.fetch = async () => ({ok:true, json:async () => ({result:10, count})});
    const stop = context.startNotificationFeed();
    await flush();
    assert.equal(context.document.title, '(2) 채팅방');
    count = 4;
    events.notification();
    assert.equal(timers.size, 1);
    await tick(500);
    assert.equal(context.document.title, '(4) 채팅방');
    count = 0;
    events['notification-read']();
    await tick(500);
    assert.equal(context.document.title, '채팅방');
    events.notification();
    stop();
    assert.equal(timers.size, 0);
});

test('SSE replay updates every inbox item but batches counts and refreshes once after an in-flight read', async () => {
    const {context, timers, tick, events} = setup({stubCount: false});
    const received = [], reads = [];
    context.document.title = '알림';
    context.fnUpdateInbox = item => received.push(item.id);
    context.fnShowBanner = () => {};
    context.fetch = path => new Promise(resolve => {
        assert.equal(path, '/api/notification/count/unread');
        reads.push(count => resolve({ok: true, json: async () => ({result: 10, count})}));
    });
    const stop = context.startNotificationFeed();
    reads[0](1);
    await flush();
    for (let id = 1; id <= 100; id++) {
        events.notification({data: JSON.stringify({id, message: '새 글', readStatus: 'UNREAD', notiGroup: 'FOLLOW'})});
    }
    assert.equal(received.length, 100);
    assert.equal(reads.length, 1);
    assert.equal(timers.size, 1);
    const updating = tick(500);
    for (let id = 1; id <= 20; id++) {
        events['notification-read']({data: JSON.stringify({notificationId: id, readBefore: '2026-12-27T12:00:00'})});
    }
    assert.equal(reads.length, 2);
    assert.equal(timers.size, 0);
    reads[1](100);
    await updating;
    assert.equal(context.document.title, '(1) 알림');
    assert.equal(timers.size, 1);
    const latest = tick(500);
    reads[2](80);
    await latest;
    assert.equal(context.document.title, '(80) 알림');
    assert.equal(timers.size, 0);
    stop();
});

test('a delayed count cannot restore a badge that was already cleared', async () => {
    const {context} = setup({stubCount:false});
    context.document.title = '내 작업실';
    const pending = [];
    context.fetch = () => new Promise(resolve => pending.push(count => resolve({
        ok:true, json:async () => ({result:10, count}),
    })));
    const before = context.fnUpdateUnreadDot();
    const after = context.fnUpdateUnreadDot();
    pending[1](0);
    await after;
    pending[0](7);
    await before;
    assert.equal(context.document.title, '내 작업실');
});

test('a short rate limit delays the stream and leaving the page cancels the pending connection', async () => {
    const {context, streams, tick} = setup({stubCount: false});
    let reads = 0;
    context.fetch = async () => ++reads % 2 === 1
        ? {status: 429, headers: new Map([['Retry-After', '1']])}
        : {ok: true, json: async () => ({result: 10, count: 0})};
    const leave = context.startNotificationFeed();
    await flush();
    leave();
    tick(1000);
    await flush();
    assert.equal(streams.length, 0);

    const stop = context.startNotificationFeed();
    await flush();
    assert.equal(streams.length, 0);
    tick(1000);
    await flush();
    assert.equal(streams.length, 1);
    assert.equal(streams[0].url, '/api/notification/stream');
    stop();
    assert.equal(streams[0].closed, true);
});

test('read events hide the matching popup and suppress delayed unread events, not newer ones', () => {
    const app = setup();
    app.context.notification = {id: 1, notiGroup: 'CHAT', url: 'room', readStatus: 'UNREAD', updateTime: '2026-10-21T12:00:00.123456'};
    app.banner.dataset.notification = JSON.stringify(app.context.notification);
    app.run("fnHandleReadEvent({notificationId: 1, readBefore: '2026-10-21T12:00:01'})");
    assert.equal(app.hidden.has('d-none'), true);
    assert.equal(app.run('fnApplyReadWatermarks(notification).readStatus'), 'READ');
    app.context.notification.updateTime = '2026-10-21T12:00:01.000001';
    assert.equal(app.run('fnApplyReadWatermarks(notification).readStatus'), 'UNREAD');
});

test('reminders navigate only after marking them read', async () => {
    const {context, run} = setup();
    context.alert = () => {};
    context.window.location = {href: '/notification'};
    for (const success of [false, true]) {
        context.fnMarkRead = async () => success;
        run("fnOpenAfterRead(1, 'ADMIN', '/todo')");
        await flush();
        assert.equal(context.window.location.href, success ? '/todo' : '/notification');
    }
});

test('stream retries are bounded and a manual retry reopens the feed', async () => {
    const {context, timers, streams, tick} = setup();
    const state = {setAttribute() {}, style: {}};
    context.document.createElement = () => state;
    const stop = context.startNotificationFeed();
    await flush();
    for (const delay of [3000, 6000, 12000, 24000, 48000]) {
        streams.at(-1).onerror();
        assert.equal(streams.at(-1).closed, true);
        tick(delay);
        await flush();
    }
    streams.at(-1).onerror();
    assert.equal(timers.size, 0);
    assert.equal(state.disabled, false);
    state.onclick();
    await flush();
    assert.equal(streams.length, 7);
    streams.at(-1).onopen();
    assert.equal(state.hidden, true);
    stop();
});

function inbox(responses) {
    const app = setup();
    const {context} = app;
    const controls = new Map();
    const requests = [];
    function element(id) {
        if (!controls.has(id)) controls.set(id, {
            children: [], textContent: '', setAttribute() {}, replaceChildren() { this.children = []; },
        });
        return controls.get(id);
    }
    context.document.querySelector = element;
    context.document.querySelectorAll = () => [];
    context.document.getElementById = element;
    context.URLSearchParams = URLSearchParams;
    context.fetch = async (url, options) => {
        requests.push({url, options});
        return responses.shift();
    };
    vm.runInContext(readFileSync(join(__dirname, '../../main/resources/static/js/notification/list.js'), 'utf8'), context);
    return {...app, requests, element};
}

const limitedHistory = seconds => new Response(null, {status: 429, headers: {'Retry-After': String(seconds)}});
const historyPage = () => Response.json({result: 10, asOf: '2026-12-27T11:00:00', nextBeforeTime: '2026-12-27T10:00:00',
    nextBeforeId: 42, hasMore: false, list: [], unreadCounts: []});

test('cached events outside the current history page do not inflate group counts or bypass pagination', async () => {
    const notifications = Array.from({length: 100}, (_, i) => ({
        id: 100 - i, notiGroup: 'FOLLOW', readStatus: 'UNREAD', updateTime: '2026-12-27T11:00:00',
    }));
    const {context, element} = inbox([Response.json({result: 10, asOf: '2026-12-27T11:00:00', hasMore: true,
        list: notifications.slice(0, 30), nextBeforeTime: '2026-12-27T11:00:00', nextBeforeId: 71,
        unreadCounts: [{group: 'FOLLOW', count: 100}]})]);
    const cards = [];
    context.fnDrawNotification = item => cards.push(item.id);
    await context.loadNotification();
    notifications.forEach(context.fnUpdateInbox);
    assert.equal(cards.length, 30);
    assert.equal(element('follow').textContent, '팔로우(100)');
    context.fnUpdateInbox({...notifications[0], id: 101, updateTime: '2026-12-27T11:00:00.000001'});
    assert.equal(cards.at(-1), 101);
    assert.equal(element('follow').textContent, '팔로우(101)');
});

test('a brief history limit retries the same filtered page once while blocking duplicate requests', async () => {
    const {context, requests, element, timers, tick} = inbox([historyPage(), limitedHistory(1), historyPage()]);
    await context.fnClick('FOLLOW');
    const loading = context.fnLoadMoreNotifications();
    await flush();
    assert.equal(element('notification-more').disabled, true);
    await context.fnLoadMoreNotifications();
    await context.fnClick('CHAT');
    assert.equal(requests.length, 2);
    tick(1000);
    await loading;
    assert.equal(requests.length, 3);
    assert.equal(requests[1].url, '/api/notification/history?period=WEEK&group=FOLLOW&asOf=2026-12-27T11%3A00%3A00&beforeTime=2026-12-27T10%3A00%3A00&beforeId=42');
    assert.deepEqual(requests[2], requests[1]);
    assert.equal(timers.size, 0);
    assert.equal(element('notification-error').textContent, '');
    assert.equal(element('notification-more').disabled, false);
    assert.match(element('notification-more').textContent, /한 달/);
});

test('a longer history limit shows the wait and manual retry preserves the requested period', async () => {
    const {context, requests, element, timers} = inbox([historyPage(), limitedHistory(24), historyPage()]);
    await context.loadNotification();
    await context.fnLoadMoreNotifications();
    assert.equal(requests.length, 2);
    assert.equal(timers.size, 0);
    assert.match(element('notification-error').textContent, /24초/);
    assert.equal(element('notification-empty').hidden, true);
    assert.equal(element('notification-more').textContent, '다시 시도');
    await context.fnLoadMoreNotifications();
    assert.deepEqual(requests[2], requests[1]);
    assert.equal(element('notification-error').textContent, '');
});
