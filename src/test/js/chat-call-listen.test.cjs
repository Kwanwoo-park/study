const {test} = require('node:test');
const assert = require('node:assert/strict');
const vm = require('node:vm');
const {readFileSync} = require('node:fs');
const {join} = require('node:path');

const code = ['core/client', 'chat/call-media', 'chat/screen-share', 'common/rtc', 'chat/audio-call']
    .map(name => readFileSync(join(__dirname, '../../main/resources/static/js', name + '.js'), 'utf8'))
    .join('\n');
const tick = () => new Promise(resolve => setImmediate(resolve));

class Stream {
    constructor(tracks = []) { this.tracks = tracks; }
    getTracks() { return [...this.tracks]; }
    removeTrack(track) { this.tracks = this.tracks.filter(item => item !== track); }
    getAudioTracks() { return this.tracks.filter(t => t.kind === 'audio'); }
    getVideoTracks() { return this.tracks.filter(t => t.kind === 'video'); }
}

async function accept({video, mediaDevices, listen = false, disconnectMic = false, resume = false}) {
    const elements = {}, sent = [], tracks = [], sections = [];
    let receive, peer;
    const element = () => ({
        dataset: {}, classList: {add() {}, remove() {}, toggle() {}},
        addEventListener(type, fn) { this[type] = fn; },
        querySelector: element, closest() { return null; }, appendChild() {}, append() {}, replaceChildren() {},
        getAttribute() {}, setAttribute() {}
    });
    class Peer {
        constructor() { peer = this; }
        addTrack(track) { tracks.push(track.kind); this.addTransceiver(track.kind, {direction: 'sendrecv'}); }
        getSenders() { return tracks.map(kind => ({track: {kind}, async replaceTrack(track) {
            assert.equal(track, null);
            tracks.splice(tracks.indexOf(kind), 1);
        }})); }
        getTransceivers() { return sections.map(([kind]) => ({receiver: {track: {kind}}})); }
        addTransceiver(kind, options) { sections.push([kind, options.direction]); }
        createOffer() { return {sdp: 'offer'}; }
        setLocalDescription() {}
    }
    const window = {location: {search: ''}, addEventListener() {}, setTimeout() {}, clearTimeout() {}, setInterval() {},
        clearInterval() {}, crypto: require('node:crypto').webcrypto};
    vm.runInNewContext(code, {
        window, URLSearchParams, clearTimeout, navigator: {mediaDevices}, MediaStream: Stream, RTCPeerConnection: Peer,
        document: {createElement: element, getElementById: id => elements[id] = element(), addEventListener() {}},
        roomId: 'room', email: 'me', createRingtone: () => ({start() {}, stop() {}}),
        loadDeviceAlerts: async () => ({calls: true}),
        fetch: async url => url.includes('/incoming') ? {status: 204}
            : {ok: true, json: async () => ({iceServers: [{urls: 'stun:example.test'}]})},
        sendChatFrame(_, data) { sent.push(data); return 0; }
    });
    window.audioCallClient.onStompConnected({connected: true, subscribe(_, fn) { receive = fn; }});
    const signal = (type, senderEmail) => receive({body: JSON.stringify({type, senderEmail, video, roomId: 'room', callId: 'call'})});
    signal('CALL', 'caller');
    await tick();
    await elements[listen ? 'audio-call-listen' : 'audio-call-accept'].click({type: 'click'});
    assert.equal(sent[0]?.type, 'ACCEPT');
    // A third participant joins. Our client must offer and reuse the same media sections on ICE restart.
    signal('ACCEPT', 'peer');
    await tick();
    peer.connectionState = 'connected';
    peer.onconnectionstatechange();
    if (resume) {
        assert.match(sent[0].resumeKey, /^[0-9a-f]{64}$/);
        window.audioCallClient.onStompDisconnected();
        window.audioCallClient.onStompConnected({connected: true, subscribe(_, fn) { receive = fn; }});
        assert.equal(sent.at(-1).type, 'RESUME');
        assert.equal(sent.at(-1).resumeKey, sent[0].resumeKey);
        peer.onicecandidate({candidate: {candidate: 'late', sdpMid: 'audio', sdpMLineIndex: 0}});
        assert.equal(sent.at(-1).type, 'RESUME');
        receive({body: JSON.stringify({roomId: 'room', callId: 'call', type: 'RESUMED',
            joined: [{email:'me'}, {email:'peer'}]})});
        await tick();
        assert.equal(sent.filter(s => s.type === 'ICE_CANDIDATE').length, 1);
        assert.equal(sent.filter(s => s.type === 'ACCEPT').length, 1);
    }
    if (disconnectMic) disconnectMic();
    peer.connectionState = 'disconnected';
    peer.onconnectionstatechange();
    await tick();
    assert.equal(sent.filter(s => s.type === 'OFFER').length, 2);
    return {tracks, sections, state: sent.filter(s => s.type === 'MEDIA').at(-1).sdp};
}

test('voice call with no capture API accepts and offers only receiving audio', async () => {
    assert.deepEqual(await accept({video: false}), {tracks: [], sections: [['audio', 'recvonly']], state: '000'});
});

test('a listening participant reuses the session key and withholds ICE until RESUMED', async () => {
    await accept({video: true, listen: true, resume: true});
});

test('video call falls back on denied or missing devices, and explicit listening skips permission entirely', async () => {
    for (const error of ['NotAllowedError', 'NotFoundError', null]) {
        let requests = 0;
        const mediaDevices = {getUserMedia() { requests++; throw new DOMException('', error); }};
        const call = await accept({video: true, mediaDevices, listen: !error});
        assert.equal(requests, error ? 1 : 0);
        assert.deepEqual(call, {tracks: [], sections: [['audio', 'recvonly'], ['video', 'recvonly']], state: '000'});
    }
});

test('normal video acceptance still sends both live tracks without extra receive sections', async () => {
    const stream = new Stream(['audio', 'video'].map(kind => ({kind, enabled: true, addEventListener() {}})));
    const call = await accept({video: true, mediaDevices: {getUserMedia: async () => stream}});
    assert.deepEqual(call, {tracks: ['audio', 'video'], sections: [['audio', 'sendrecv'], ['video', 'sendrecv']], state: '110'});
});

test('unplugging the microphone during a video call stops both senders without hanging up', async () => {
    const inputs = ['audio', 'video'].map(kind => ({
        kind, enabled: true, addEventListener(type, fn) { this[type] = fn; }, stop() { this.stopped = true; }
    }));
    const call = await accept({video: true, mediaDevices: {getUserMedia: async () => new Stream(inputs)},
        disconnectMic: () => inputs[0].ended()});
    assert.ok(inputs.every(track => track.stopped));
    assert.deepEqual(call.tracks, []);
    assert.equal(call.state, '000');
});
