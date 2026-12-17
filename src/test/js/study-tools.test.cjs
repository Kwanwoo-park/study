const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const {inspect} = require('../../../tools/secret-check.cjs');
const share = vm.runInNewContext(fs.readFileSync('src/main/resources/static/js/chat/screen-share.js','utf8')+';callScreenShare');

test('scan flags credentials and dotenv without printing their values', () => {
    const hits = [];
    const token = 'ghp_' + 'a'.repeat(40);
    inspect(['diff --git a/.env b/.env','+++ b/.env','@@ -0,0 +1 @@','+'+token].join('\n'), (...args)=>hits.push(args));
    assert.deepEqual(hits.map(h=>h[2]),['private file','provider token']);
    assert.ok(!JSON.stringify(hits).includes(token));
});

test('browser stop restores disabled camera for group and hangup discards late permission', async () => {
    const camera = {kind:'video',enabled:false};
    const sender = {track:camera,async replaceTrack(track){this.track=track;}};
    const display = {kind:'video',addEventListener(_,listener){this.end=listener;},stop(){this.stopped=true;}};
    const stream = {getTracks:()=>[display], getVideoTracks:()=>[display]};
    const screen = share([{connection:{getSenders:()=>[sender]}}],async()=>stream,()=>{},assert.fail);
    await screen.toggle(camera);
    assert.equal(sender.track,display);
    assert.equal(screen.outgoing(camera),display);
    await display.end();
    assert.equal(sender.track,camera);
    assert.equal(camera.enabled,false);
    display.stopped=false;
    const request=screen.toggle(camera);
    screen.close();
    await request;
    assert.ok(display.stopped);
    assert.equal(sender.track,camera);
});
