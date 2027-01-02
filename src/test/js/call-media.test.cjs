const {test} = require('node:test');
const assert = require('node:assert/strict');
const vm = require('node:vm');
const fs = require('node:fs');
const path = require('node:path');
const code = fs.readFileSync(path.join(__dirname, '../../main/resources/static/js/chat/call-media.js'), 'utf8');

test('switching microphones keeps mute and releases a late capture after hangup', async () => {
    const track = () => ({enabled: true, stop() { this.stopped = true; }});
    const first = track(), second = track(), late = track();
    first.enabled = false;
    let stream = {
        mic: first, getAudioTracks() { return [this.mic]; },
        removeTrack() { this.mic = null; }, addTrack(input) { this.mic = input; }
    };
    const sender = {track: first, async replaceTrack(input) { this.track = input; }};
    const peers = new Map([['peer', {connection: {getSenders: () => [sender]}}]]);
    const inputs = [second, late];
    const navigator = {mediaDevices: {getUserMedia: async () => ({getAudioTracks: () => [inputs.shift()]})}};
    const media = vm.runInNewContext(code + '\ncallMedia', {navigator})(peers);
    await media.changeMicrophone('mic', () => stream, (_, input) => assert.equal(input, second));
    assert.equal(first.stopped, true);
    assert.equal(second.enabled, false);
    assert.equal(sender.track, second);
    const changing = media.changeMicrophone('next', () => stream, assert.fail);
    stream = null;
    await changing;
    assert.equal(late.stopped, true);
    assert.equal(sender.track, second);
});

test('recovery coalesces disconnects, ignores stale peers and clears media on hangup', () => {
    let timer, stops = 0, offers = 0, failures = 0, closed = 0;
    const window = {setTimeout(fn) {timer = fn; return 1;}, clearTimeout() {timer = null;}};
    const peer = () => ({offerer: true, connection: {close() { closed++; }}});
    const peers = new Map([['test', peer()]]);
    const media = vm.runInNewContext(code + '\ncallMedia', {window})(peers);
    const retry = () => media.recover('test', () => offers++, () => failures++);
    retry();
    retry();
    assert.equal(offers, 1);
    const stale = timer;
    media.remove('test');
    peers.set('test', peer());
    stale();
    assert.equal(failures, 0);
    retry();
    timer();
    assert.equal(failures, 1);
    retry();
    const audio = {srcObject: {}};
    media.close({getTracks: () => [{stop() {stops++;}}]}, {querySelectorAll: () => [audio], replaceChildren() {}});
    assert.equal(peers.size, 0);
    assert.equal(timer, null);
    assert.equal(stops, 1);
    assert.equal(closed, 2);
    assert.equal(audio.srcObject, null);
});

test('ICE candidates wait for a remote description and retain their arrival order', async () => {
    const steps = [];
    const connection = {
        async setRemoteDescription(description) {
            this.remoteDescription = description;
            steps.push(description.type);
        },
        async addIceCandidate({candidate}) { steps.push(candidate); }
    };
    const peer = {connection, pendingCandidates: []};
    const media = vm.runInNewContext(code + '\ncallMedia')(new Map([['peer', peer]]));
    media.addCandidate(peer, {candidate: 'first'});
    media.addCandidate(peer, {candidate: 'second'});
    assert.deepEqual(steps, []);
    await media.setRemote(peer, 'offer', 'sdp');
    await media.addCandidate(peer, {candidate: 'live'});
    assert.deepEqual(steps, ['offer', 'first', 'second', 'live']);
    assert.deepEqual(peer.pendingCandidates, []);
});

test('call quality combines selected routes and incoming packets even when a peer leaves', async () => {
    function peer(seconds, lost, received) {
        return {connection: {getStats: async () => [
            {type: 'candidate-pair', state: 'succeeded', nominated: false, currentRoundTripTime: 10},
            {type: 'candidate-pair', state: 'succeeded', nominated: true, currentRoundTripTime: seconds},
            {type: 'inbound-rtp', packetsLost: lost, packetsReceived: received},
        ]}};
    }
    const peers = new Map([
        ['first', peer(0.01, 2, 48)],
        ['second', peer(0.03, -1, 150)],
        ['left', {connection: {getStats: async () => { throw new Error('closed'); }}}],
    ]);
    const media = vm.runInNewContext(code + '\ncallMedia')(peers);
    assert.deepEqual({...await media.measureQuality()}, {rttMs: 20, lossPercent: 1});
    peers.clear();
    assert.deepEqual({...await media.measureQuality()}, {rttMs: null, lossPercent: null});
});
