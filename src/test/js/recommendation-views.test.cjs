const {test} = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const {join} = require('node:path');
const vm = require('node:vm');

const script = readFileSync(join(__dirname, '../../main/resources/static/js/recommendation-views.js'), 'utf8');
const player = readFileSync(join(__dirname, '../../main/resources/static/js/video-durations.js'), 'utf8');
const flush = () => new Promise(resolve => setImmediate(resolve));

function openVideo(provider, video = null, {preview = false, storage = new Map(), source = 'source'} = {}) {
    const labels = [{}, {}];
    const requests = [];
    const sdk = [];
    const screen = Object.assign(new EventTarget(), {
        dataset: {videoId: preview ? undefined : '42', provider, source},
        querySelector: name => name === 'video' ? video : {},
    });
    const url = Object.assign(new EventTarget(), {value: 'initial', defaultValue: 'initial'});
    const field = {value: ''};
    const badges = [source, source, 'other'].map(key => ({
        dataset: {duration: key}, hidden: true, setAttribute(name, value) { this[name] = value; },
    }));
    const sessionStorage = {getItem: key => storage.get(key), setItem: (key, value) => storage.set(key, value)};
    const window = new EventTarget();
    const document = {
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
    vm.runInContext(script, context);
    vm.runInContext(player, context);
    return {window, labels, requests, sdk, badges, url, field};
}

test('direct playback updates the player and its card once even after resuming', async () => {
    let playing;
    const {requests, labels, sdk} = openVideo('동영상 파일', {
        played: {length: 0},
        addEventListener(name, callback) { if (name === 'playing') playing = callback; },
    });
    assert.equal(requests.length, 0);
    assert.equal(sdk.length, 0);
    playing();
    playing();
    await flush();
    assert.equal(requests.length, 1);
    assert.equal(requests[0].url, '/recommendation/42/view');
    assert.equal(requests[0].options.method, 'POST');
    assert.equal(requests[0].options.headers['X-XSRF-TOKEN'], 'form-token');
    assert.deepEqual(labels.map(label => label.textContent), ['조회수 1,234회', '조회수 1,234회']);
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
    const video = Object.assign(new EventTarget(), {played: {length: 0}, duration: Infinity});
    const {field, url, badges, requests} = openVideo('동영상 파일', video, {preview: true});
    assert.equal(field.value, '');
    video.duration = 59.7;
    video.dispatchEvent(new Event('loadedmetadata'));
    assert.equal(field.value, '1:00');
    assert.equal(badges[0].dateTime, 'PT60S');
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
    const gallery = openVideo(null, null, {storage});
    assert.equal(gallery.badges[0].hidden, true);
    const video = Object.assign(new EventTarget(), {played: {length: 0}, duration: 15});
    openVideo('동영상 파일', video, {storage});
    gallery.window.dispatchEvent(new Event('pageshow'));
    assert.equal(gallery.badges[0].textContent, '0:15');
    assert.equal(gallery.badges[2].hidden, true);
    assert.equal(gallery.requests.length, 0);
    assert.equal(gallery.sdk.length, 0);
    assert.equal(openVideo(null, null, {storage, source: 'changed'}).badges[0].hidden, true);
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
    vm.runInNewContext(player, {document, window, fetch, IntersectionObserver, setTimeout, clearTimeout});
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
