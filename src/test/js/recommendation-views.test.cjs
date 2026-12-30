const {test} = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const {join} = require('node:path');
const vm = require('node:vm');

const {bindVideoActions} = require('../../main/resources/static/js/recommendation/watch.mjs');
const client = readFileSync(join(__dirname, '../../main/resources/static/js/core/client.js'), 'utf8');
const player = readFileSync(join(__dirname, '../../main/resources/static/js/video-durations.js'), 'utf8');
const flush = () => new Promise(setImmediate);

function openVideo(provider, {duration, preview = false, storage = new Map()} = {}) {
    const video = provider === '동영상 파일' ? Object.assign(new EventTarget(), {played: [], duration}) : null;
    const labels = [{}, {}];
    const requests = [];
    const sdk = [];
    const screen = Object.assign(new EventTarget(), {
        dataset: {videoId: preview ? undefined : '42', provider, source: 'source'},
        querySelector: name => name === 'video' ? video : {},
    });
    const url = Object.assign(new EventTarget(), {value: 'initial', defaultValue: 'initial'});
    const field = {value: ''};
    const badges = ['source', 'source', 'other'].map(key => ({
        dataset: {duration: key}, hidden: true, setAttribute() {},
    }));
    const sessionStorage = {getItem: key => storage.get(key), setItem: (key, value) => storage.set(key, value)};
    const window = new EventTarget();
    const document = {
        addEventListener() {},
        querySelector(name) {
            if (name.startsWith('meta')) return preview ? null : {content: 'form-token'};
            if (name === '#video-url') return preview ? url : null;
            if (name === '#video-duration') return preview ? field : null;
            if (!provider || (preview && name.includes('[data-video-id]'))) return null;
            return screen;
        },
        querySelectorAll: name => name === '[data-views="42"]' ? labels : badges,
        createElement: () => ({}),
        head: {append: tag => sdk.push(tag)},
    };
    const fetch = async (url, options) => {
        requests.push({url, options});
        return {status: 200, json: async () => 1234};
    };
    const context = vm.createContext({window, document, fetch, Event, sessionStorage});
    vm.runInContext(client, context);
    bindVideoActions(context);
    vm.runInContext(player, context);
    return {window, labels, requests, sdk, badges, url, field, video};
}

test('saving from the catalog works without a player and updates both save buttons', async () => {
    let click;
    const buttons = [1, 2].map(() => ({
        dataset: {saveVideo: '42'}, getAttribute() { return 'false'; },
        setAttribute(key, value) { this[key] = value; }
    }));
    const document = {
        querySelector: name => name.startsWith('meta') ? {content: 'form-token'} : null,
        querySelectorAll: () => buttons,
        addEventListener(name, listener) { if (name === 'click') click = listener; }
    };
    const calls = [];
    const context = vm.createContext({document, alert: assert.fail, fetch: (url, options) => {
        calls.push({url, options});
        return {ok: true};
    }});
    vm.runInContext(client, context);
    bindVideoActions(context);
    const event = {target: {closest: () => buttons[0]}};
    await Promise.all([click(event), click(event)]);
    assert.equal(calls.length, 1);
    assert.equal(calls[0].url, '/recommendation/42/save?saved=true');
    assert.equal(calls[0].options.headers['X-XSRF-TOKEN'], 'form-token');
    assert.ok(buttons.every(button => !button.disabled && button['aria-pressed'] === 'true'));
});

test('direct playback updates the player and its card once even after resuming', async () => {
    const {requests, labels, sdk, video} = openVideo('동영상 파일');
    assert.equal(requests.length, 0);
    assert.equal(sdk.length, 0);
    video.dispatchEvent(new Event('playing'));
    video.dispatchEvent(new Event('playing'));
    await flush();
    assert.equal(requests.length, 1);
    assert.equal(requests[0].url, '/recommendation/42/view');
    assert.equal(requests[0].options.method, 'POST');
    assert.equal(requests[0].options.headers['X-XSRF-TOKEN'], 'form-token');
    for (const label of labels) assert.match(label.textContent, /1,234/);
});

test('YouTube ignores ready, paused and buffering until the video plays', async () => {
    const {window, requests, sdk, badges} = openVideo('YouTube');
    let events;
    window.YT = {
        PlayerState: {PLAYING: 1},
        Player: class { constructor(frame, options) { events = options.events; } },
    };
    assert.equal(sdk[0].src, 'https://www.youtube.com/iframe_api');
    window.onYouTubeIframeAPIReady();
    const target = {getPlayerState: () => -1, getDuration: () => 0};
    events.onReady({target});
    assert.equal(badges[0].hidden, true);
    target.getDuration = () => 3723;
    for (const data of [2, 3, 5]) events.onStateChange({target, data});
    assert.equal(requests.length, 0);
    assert.deepEqual(badges.map(label => label.textContent), ['1:02:03', '1:02:03', undefined]);
    for (const data of [1, 2, 1]) events.onStateChange({target, data});
    await flush();
    assert.equal(requests.length, 1);
});

test('Vimeo autoplay before SDK initialization and a later playing event count once', async () => {
    const {window, requests, sdk, badges} = openVideo('Vimeo');
    let playing;
    window.Vimeo = {
        Player: class {
            on(name, callback) { if (name === 'playing') playing = callback; }
            async getDuration() { return 65.2; }
            async getPlayed() { return [[0, 1]]; }
        },
    };
    assert.equal(sdk[0].src, 'https://player.vimeo.com/api/player.js');
    assert.equal(requests.length, 0);
    sdk[0].onload();
    await flush();
    assert.equal(badges[0].textContent, '1:05');
    assert.equal(requests.length, 1);
    await playing();
    assert.equal(requests.length, 1);
});

test('preview reads file metadata without counting views or overwriting edits', () => {
    const {field, url, video, requests} = openVideo('동영상 파일', {preview: true, duration: Infinity});
    assert.equal(field.value, '');
    video.duration = 59.7;
    video.dispatchEvent(new Event('loadedmetadata'));
    assert.equal(field.value, '1:00');
    field.value = '1:15';
    video.dispatchEvent(new Event('durationchange'));
    assert.equal(field.value, '1:15');
    url.value = 'changed';
    url.dispatchEvent(new Event('input'));
    video.dispatchEvent(new Event('durationchange'));
    assert.equal(field.value, '');
    video.dispatchEvent(new Event('playing'));
    assert.equal(requests.length, 0);
});

test('returning to the gallery restores only the matching source without loading players', () => {
    const storage = new Map();
    const gallery = openVideo(null, {storage});
    assert.equal(gallery.badges[0].hidden, true);
    openVideo('동영상 파일', {duration: 15, storage});
    gallery.window.dispatchEvent(new Event('pageshow'));
    assert.equal(gallery.badges[0].textContent, '0:15');
    assert.equal(gallery.badges[2].hidden, true);
    assert.equal(gallery.requests.length, 0);
    assert.equal(gallery.sdk.length, 0);
});

test('visible file and Vimeo covers can show durations before playback, with no view event', async () => {
    const labels = ['file', 'vimeo'].map(duration => ({dataset: {duration}, hidden: true, setAttribute() {}}));
    const covers = ['동영상 파일', 'Vimeo'].map((provider, index) => ({
        dataset: {provider, metadataUrl: index ? 'https://vimeo.com/123' : 'https://cdn.example.test/test.mp4'},
        querySelector: () => labels[index],
    }));
    const requests = [];
    let intersect;
    class IntersectionObserver {
        constructor(callback) { intersect = callback; }
        observe() {}
        unobserve() {}
    }
    const probe = {duration: 65, removeAttribute() {}, load() {}};
    const document = {
        querySelector: () => null,
        querySelectorAll: name => name.startsWith('time') ? labels : covers,
        createElement: name => { assert.equal(name, 'video'); return probe; },
    };
    const fetch = async url => {
        requests.push(url);
        return {ok: true, json: async () => ({duration: 59})};
    };
    const window = Object.assign(new EventTarget(), {IntersectionObserver, navigator: {}});
    vm.runInNewContext(client + '\n' + player, {document, window, fetch, IntersectionObserver, setTimeout, clearTimeout});
    assert.equal(probe.src, undefined);
    assert.equal(requests.length, 0);
    intersect(covers.map(target => ({target, isIntersecting: true})));
    assert.equal(probe.src, covers[0].dataset.metadataUrl);
    assert.equal(probe.preload, 'metadata');
    probe.onloadedmetadata();
    await flush();
    assert.deepEqual(labels.map(label => label.textContent), ['1:05', '0:59']);
    assert.deepEqual(requests, ['https://vimeo.com/api/oembed.json?url=https%3A%2F%2Fvimeo.com%2F123']);
});

test('embedded playback accepts only a provider ID and reports a view after playback', () => {
    const source = readFileSync(join(__dirname, '../../main/resources/static/js/embedded-video.js'), 'utf8');
    function open(hash) {
        const window = {};
        const screen = Object.assign(new EventTarget(), {dataset: {}, append(frame) { this.frame = frame; }});
        const document = {querySelector: () => screen, createElement: () => ({})};
        vm.runInNewContext(source, {window, document, URLSearchParams, location: {hash, origin: 'https://example.invalid'}});
        return {window, screen};
    }
    assert.equal(open('#yt=bad&at=0').window.readPlayback(), 'error');
    assert.equal(open('#vimeo=1234/abc123&at=12').screen.frame.src, 'https://player.vimeo.com/video/1234?dnt=1&h=abc123#t=12s');
    const {window, screen} = open('#yt=abc123XYZ_-&at=20');
    assert.match(screen.frame.src, /enablejsapi=1&start=20/);
    assert.equal(window.readPlayback(), 'waiting');
    let active = false, time = 20;
    window.studyVideo.attach({time: () => time, length: () => 92, playing: () => active, seek: at => time = at,
        play: () => active = true, pause: () => active = false});
    assert.equal(window.readPlayback(-1, false), '20,92,ready');
    window.readPlayback(38, true);
    assert.equal(window.readPlayback(38, true), '38,92,started');
    window.readPlayback(39, false);
    assert.equal(time, 38);
    assert.equal(active, false);
    assert.equal(window.readPlayback(-1, false), '38,92,paused');
    screen.dispatchEvent(Object.assign(new Event('video-stop'), {detail: 'ended'}));
    assert.equal(window.readPlayback(-1, false), '38,92,ended');
});
