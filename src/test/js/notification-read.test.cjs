const {test} = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const {join} = require('node:path');
const vm = require('node:vm');

function setup({stubCount = true} = {}) {
    const hidden = new Set();
    const banner = {dataset: {}, classList: {add: value => hidden.add(value)}};
    const context = vm.createContext({
        document: {body: {}, addEventListener() {}, querySelector() {return null;}, getElementById: id => id === 'notification-banner' ? banner : null},
        window: {}, localStorage: {getItem() {return null;}}, console,
    });
    for (const name of ['read.js', 'ringtone.js', 'call-alerts.js', 'common.js']) {
        vm.runInContext(readFileSync(join(__dirname, '../../main/resources/static/js/common', name), 'utf8'), context);
    }
    if (stubCount) vm.runInContext('fnUpdateUnreadDot = async () => {};', context);
    return {context, banner, hidden, run: code => vm.runInContext(code, context)};
}

test('a short rate limit delays the stream and leaving the page cancels the pending connection', async () => {
    const {context, run} = setup({stubCount: false});
    const timers = [];
    const streams = [];
    let reads = 0;
    context.fetch = async () => ++reads % 2 === 1
        ? {status: 429, headers: new Map([['Retry-After', '1']])}
        : {ok: true, json: async () => ({result: 10, count: 0})};
    context.setTimeout = handler => timers.push(handler);
    context.EventSource = class {
        constructor(url) { this.url = url; streams.push(this); }
        addEventListener() {}
        close() { this.closed = true; }
    };
    run('callAlerts.restore = async () => {};');
    const flush = () => new Promise(resolve => setImmediate(resolve));
    const leave = context.startNotificationFeed();
    await flush();
    leave();
    timers.shift()();
    await flush();
    assert.equal(streams.length, 0);

    const stop = context.startNotificationFeed();
    await flush();
    assert.equal(streams.length, 0);
    timers.shift()();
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

test('failed read requests do not navigate away', async () => {
    const app = setup();
    app.context.alert = () => {};
    app.run("fnMarkRead = () => Promise.resolve(false); fnNotificationMove = () => {throw new Error('must not navigate');}; fnOpenAfterRead(1, 'CHAT', 'room')");
    await new Promise(resolve => setImmediate(resolve));
});

test('a due date reminder opens the personal to-do list after marking it read', async () => {
    const app = setup();
    app.context.window.location = {};
    app.run("fnMarkRead = () => Promise.resolve(true); fnOpenAfterRead(1, 'ADMIN', '/todo')");
    await new Promise(resolve => setImmediate(resolve));
    assert.equal(app.context.window.location.href, '/todo');
});

test('stream retries are bounded and a manual retry reopens the feed', async () => {
    const {context, run} = setup();
    const timers = [], streams = [];
    const state = {setAttribute() {}, style: {}};
    context.document.createElement = () => state;
    context.setTimeout = (callback, delay) => timers.push({callback, delay});
    context.EventSource = class {
        constructor() {streams.push(this);}
        addEventListener() {}
        close() {this.closed = true;}
    };
    run('callAlerts.restore = async () => {};');
    const flush = () => new Promise(resolve => setImmediate(resolve));
    const stop = context.startNotificationFeed();
    await flush();
    for (const delay of [3000, 6000, 12000, 24000, 48000]) {
        streams.at(-1).onerror();
        assert.equal(streams.at(-1).closed, true);
        const timer = timers.shift();
        assert.equal(timer.delay, delay);
        timer.callback();
        await flush();
    }
    streams.at(-1).onerror();
    assert.equal(timers.length, 0);
    assert.equal(state.disabled, false);
    state.onclick();
    await flush();
    assert.equal(streams.length, 7);
    streams.at(-1).onopen();
    assert.equal(state.hidden, true);
    stop();
});
