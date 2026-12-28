const test = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const {resolve} = require('node:path');
const vm = require('node:vm');

const source = readFileSync(resolve(__dirname, '../../main/resources/static/js/chat/client-tools.js'), 'utf8');

function room(fetch) {
    const elements = new Map();
    function get(id) {
        if (!elements.has(id)) elements.set(id, {
            value: '', hidden: true, disabled: false, addEventListener() {}, replaceChildren() {}
        });
        return elements.get(id);
    }
    get('room').value = 'team';
    const delays = [];
    const window = {addEventListener() {}};
    vm.runInNewContext(source, {
        window, document: {getElementById: get}, fetch, Blob, crypto: require('node:crypto').webcrypto,
        confirm: () => true, clearTimeout() {},
        setTimeout(callback, millis) {
            delays.push(millis);
            if (millis < 3500) callback();
        }
    });
    return {get, window, delays};
}

test('a draft conflict keeps unsent text and requires a fresh revision before saving', async () => {
    let sent;
    const {get} = room(async (_, {method, body}) => {
        if (method === 'GET') return Response.json({content: '초안', revision: 7});
        sent = JSON.parse(body);
        return new Response(null, {status: 409});
    });
    get('chat').value = '내가 쓰던 글';
    await get('draft-load').onclick();
    assert.equal(get('draft-save').disabled, false);
    get('draft-save').onclick();
    await new Promise(setImmediate);
    assert.deepEqual(sent, {content: '내가 쓰던 글', revision: 7});
    assert.equal(get('chat').value, '내가 쓰던 글');
    assert.match(get('room-draft-status').textContent, /새로고침/);
    assert.equal(get('draft-save').disabled, true);
    assert.equal(get('draft-load').disabled, false);
});

test('a rate-limited file chunk retries at the same offset before advancing', async () => {
    const offsets = [];
    const size = 1024 * 1024 + 1;
    const {get, delays} = room(async (path, {method, body}) => {
        if (method === 'GET') return Response.json([]);
        if (method === 'POST') return Response.json({ready: false, offset: 0});
        const offset = Number(new URL(path, 'https://example.test').searchParams.get('offset'));
        offsets.push(offset);
        if (offsets.length === 1) return new Response(null, {status: 429, headers: {'Retry-After': '2'}});
        return Response.json({ready: offset + body.size === size, offset: offset + body.size});
    });
    get('room-file').files = [Object.assign(new Blob([new Uint8Array(size)]), {name: 'file.txt'})];
    get('room-file').onchange();
    await get('room-upload').onclick();
    assert.deepEqual(delays, [2000, 100]);
    assert.deepEqual(offsets, [0, 0, size - 1]);
    assert.equal(get('room-upload').disabled, true);
    assert.equal(get('room-files-status').textContent, '전송했어요.');
});

test('room events filter unrelated calls and the current user’s typing', () => {
    const {window, get} = room();
    const taken = [];
    window.audioCallClient = {taken: id => taken.push(id)};
    let receive;
    window.chatRoomTools.connect({subscribe(path, listener) {
        assert.equal(path, '/user/queue/chat-events');
        receive = event => listener({body: JSON.stringify({roomId: 'team', ...event})});
    }});
    receive({action: 'CALL_TAKEN', roomId: 'other', id: 'other-call'});
    receive({action: 'CALL_TAKEN', id: 'call'});
    assert.deepEqual(taken, ['call']);
    receive({action: 'TYPING', mine: true});
    assert.equal(get('chat-typing').hidden, true);
    receive({action: 'TYPING', actor: '참여자'});
    assert.equal(get('chat-typing').hidden, false);
    assert.match(get('chat-typing').textContent, /참여자/);
});
