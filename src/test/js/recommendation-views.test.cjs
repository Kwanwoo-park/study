const {test} = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const {join} = require('node:path');
const vm = require('node:vm');

const script = readFileSync(join(__dirname, '../../main/resources/static/js/recommendation-views.js'), 'utf8');
const flush = () => new Promise(resolve => setImmediate(resolve));

function openVideo(provider, video = null) {
    const labels = [{}, {}];
    const requests = [];
    const sdk = [];
    const screen = {
        dataset: {videoId: '42', provider},
        querySelector: name => name === 'video' ? video : {},
    };
    const window = {};
    const document = {
        querySelector: name => name.startsWith('meta') ? {content: 'form-token'} : screen,
        querySelectorAll: name => name === '[data-views="42"]' ? labels : [],
        createElement: () => ({}),
        head: {append: tag => sdk.push(tag)},
    };
    const fetch = async (url, options) => {
        requests.push({url, options});
        return {status: 200, json: async () => 1234};
    };
    vm.runInNewContext(script, {window, document, fetch});
    return {window, labels, requests, sdk};
}

test('direct playback updates the player and its card once even after resuming', async () => {
    let playing;
    const {requests, labels, sdk} = openVideo('동영상 파일', {
        played: {length: 0},
        addEventListener(name, callback) { if (name === 'playing') playing = callback; },
    });
    assert.equal(requests.length, 0);
    assert.equal(sdk.length, 0);
    await playing();
    await playing();
    assert.equal(requests.length, 1);
    assert.equal(requests[0].url, '/recommendation/42/view');
    assert.equal(requests[0].options.method, 'POST');
    assert.equal(requests[0].options.headers['X-XSRF-TOKEN'], 'form-token');
    assert.deepEqual(labels.map(label => label.textContent), ['조회수 1,234회', '조회수 1,234회']);
});

test('YouTube ignores ready, paused and buffering until the video plays', async () => {
    const {window, requests, sdk} = openVideo('YouTube');
    let events;
    window.YT = {
        PlayerState: {PLAYING: 1},
        Player: class { constructor(frame, options) { events = options.events; } },
    };
    assert.equal(sdk[0].src, 'https://www.youtube.com/iframe_api');
    window.onYouTubeIframeAPIReady();
    events.onReady({target: {getPlayerState: () => -1}});
    for (const data of [2, 3, 5]) events.onStateChange({data});
    assert.equal(requests.length, 0);
    for (const data of [1, 2, 1]) events.onStateChange({data});
    await flush();
    assert.equal(requests.length, 1);
});

test('Vimeo autoplay before SDK initialization and a later playing event count once', async () => {
    const {window, requests, sdk} = openVideo('Vimeo');
    let playing;
    window.Vimeo = {
        Player: class {
            on(name, callback) { if (name === 'playing') playing = callback; }
            async getPlayed() { return [[0, 1]]; }
        },
    };
    assert.equal(sdk[0].src, 'https://player.vimeo.com/api/player.js');
    assert.equal(requests.length, 0);
    sdk[0].onload();
    await flush();
    assert.equal(requests.length, 1);
    await playing();
    assert.equal(requests.length, 1);
});
