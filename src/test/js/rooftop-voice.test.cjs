const {test} = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const {join} = require('node:path');
const vm = require('node:vm');

const source = path => readFileSync(join(__dirname, '../../main/resources/static/js', path), 'utf8');
const code = [source('core/client.js'), source('common/rtc.js'),
    source('playground/voice.mjs').replace('export ', ''), 'rooftopVoice'].join('\n');
const tick = () => new Promise(resolve => setImmediate(resolve));

function room(mediaDevices) {
    const elements = {}, peers = [], messages = [], requests = [];
    const document = {
        getElementById(id) {
            return elements[id] = {
                classList: {toggle() {}}, setAttribute() {},
                addEventListener(type, fn) { this[type] = fn; },
                append(audio) { this.player = audio; }
            };
        },
        createElement() { return {play() { this.played = true; }, pause() {}, remove() {}}; }
    };
    class Peer {
        constructor(config) { this.config = config; peers.push(this); this.iceGatheringState = 'complete'; }
        addTrack(track) { this.track = track; }
        addTransceiver(kind, options) { this.transceiver = [kind, options.direction]; }
        createOffer() { return {type: 'offer', sdp: 'a=candidate:1'}; }
        createAnswer() { return {type: 'answer', sdp: 'a=candidate:1'}; }
        setLocalDescription(desc) { this.localDescription = desc; }
        setRemoteDescription(desc) { this.remoteDescription = desc; }
        close() { this.closed = true; }
    }
    const createVoice = vm.runInNewContext(code, {
        document, navigator: {mediaDevices}, window: {RTCPeerConnection: Peer}, RTCPeerConnection: Peer,
        MediaStream: class {constructor(tracks) {this.tracks = tracks;}},
        AbortController, clearTimeout, setTimeout, performance,
        fetch: async (url, options) => {
            requests.push({url, options});
            return Response.json({iceServers: [{urls: 'stun:example.test'}]});
        }
    });
    const voice = createVoice((type, data) => messages.push({type, ...data}));
    voice.connect('b');
    return {voice, peers, messages, elements, requests};
}

test('missing or denied microphone still negotiates incoming audio and plays the remote track', async () => {
    for (const devices of [undefined, {async getUserMedia() { throw new Error('denied'); }}]) {
        const {voice, peers, messages, elements} = room(devices);
        assert.equal(elements['voice-join'].disabled, false);
        elements['voice-join'].click();
        await tick();
        assert.equal(messages[0].type, 'voiceJoin');
        voice.roster([{voiceId: 'b.1'}, {voiceId: 'c.1'}]);
        await tick();
        assert.deepEqual(peers[0].transceiver, ['audio', 'recvonly']);
        assert.equal(messages[1].kind, 'offer');
        assert.equal(elements['voice-mute'].hidden, true);
        assert.match(elements['voice-status'].textContent, /듣기만/);
        const track = {kind: 'audio'};
        peers[0].ontrack({track});
        const player = elements['voice-audio'].player;
        assert.equal(player.played, true);
        assert.equal(player.srcObject.tracks[0], track);
        voice.disconnect();
        assert.equal(player.srcObject, null);
    }
});

test('listen button skips capture and answers using the existing audio section', async () => {
    let captures = 0;
    const {voice, peers, messages, elements, requests} = room({getUserMedia() { captures++; }});
    await elements['voice-listen'].click();
    voice.roster([{voiceId: 'a.1'}, {voiceId: 'b.1'}]);
    voice.signal({from: 'a.1', to: 'b.1', kind: 'offer', sdp: 'm=audio'});
    await tick();
    assert.equal(captures, 0);
    assert.equal(requests.length, 1);
    assert.equal(requests[0].url, '/api/chat/audio/ice-servers');
    const {signal, credentials, cache} = requests[0].options;
    assert.equal(credentials, 'same-origin');
    assert.equal(cache, 'no-store');
    assert.equal(signal.aborted, false);
    assert.equal(peers[0].config.iceServers[0].urls, 'stun:example.test');
    assert.equal(peers[0].transceiver, undefined);
    assert.equal(peers[0].track, undefined);
    assert.equal(messages[1].kind, 'answer');
    voice.disconnect();
    assert.equal(signal.aborted, true);
});

test('losing a working microphone keeps peers connected and switches to listening', async () => {
    const track = {addEventListener(type, fn) { this[type] = fn; }};
    const {voice, peers, messages, elements} = room({getUserMedia: async () => ({getAudioTracks: () => [track]})});
    elements['voice-join'].click();
    await tick();
    voice.roster([{voiceId: 'b.1'}, {voiceId: 'c.1'}]);
    assert.equal(peers[0].track, track);
    elements['voice-mute'].click();
    assert.equal(track.enabled, false);
    track.ended();
    assert.equal(elements['voice-mute'].hidden, true);
    assert.match(elements['voice-status'].textContent, /듣기만/);
    assert.ok(!peers[0].closed);
    assert.ok(!messages.some(m => m.type === 'voiceLeave'));
});
