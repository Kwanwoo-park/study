const {test} = require('node:test');
const assert = require('node:assert/strict');
const {roomApi, withCore} = require('./chat-room-fixture.cjs');
const {bindRoomDetails} = require('../../main/resources/static/js/chat/room-details.mjs');
const {createChatPreviews} = require('../../main/resources/static/js/chat/previews.mjs');
const {TemplateElement} = require('./template-fixture.cjs');

class Element extends EventTarget {
    children = [];
    classList = {add() {}, remove() {}, toggle() {}};
    set innerHTML(value) { assert.fail('Member names and photo metadata must be rendered as text'); }
    append(...nodes) { this.children.push(...nodes); }
    replaceChildren(...nodes) { this.children = nodes; }
    setAttribute() {}
    getBoundingClientRect() { return {}; }
    focus() {}
    click() { this.dispatchEvent(new Event('click')); }
}

const details = {participants: [
    {name: '나', email: 'me@example.test', me: true},
    {name: '<script>not HTML</script>', email: 'a+b@example.test', me: false}
]};
const photo = {id: 24, messageId: 'message-a', imgSrc: 'https://example.test/photo.png'};

async function openRoom(reply) {
    const nodes = {};
    const getElementById = id => nodes[id] ??= new Element();
    const element = name => getElementById(`chat-details-${name}`);
    const previews = [];
    const window = new EventTarget();
    window.location = {origin: 'https://example.test'};
    window.openChatImageModal = (sources, index) => previews.push({sources: Array.from(sources), index});
    getElementById('room').value = 'room-a';
    Object.assign(window, {
        document: {body: new Element(), getElementById, createElement: () => new Element(), addEventListener() {}},
        clearTimeout, setTimeout,
        fetch: async (path, options) => {
            const {status = 200, body} = await reply(path, options);
            return {status, ok: status === 200, json: async () => body};
        },
    });
    bindRoomDetails(window, roomApi(window), {refresh() {}, close() {}});
    async function click(name) {
        element(name).click();
        await new Promise(setImmediate);
    }
    await click('open');
    return {element, click, previews, getElementById};
}

test('private and common names save separately and update the header without discarding another draft', async () => {
    const requests = [];
    let room = {...details, canRename: true, groupName: '', name: '민수', participantCount: 2};
    const {element, getElementById, click} = await openRoom((path, options) => {
        if (path.endsWith('/images')) return {body: {images: []}};
        if (options.method === 'PUT') {
            const {name} = JSON.parse(options.body);
            requests.push([path, name]);
            const key = path.endsWith('/alias') ? 'alias' : 'groupName';
            room = {...room, [key]: name};
            room.name = room.alias || room.groupName || '민수';
            room.showParticipantCount = Boolean(room.alias || room.groupName);
        }
        return {body: room};
    });
    async function submit(key) {
        element(key + '-form').dispatchEvent(new Event('submit'));
        await new Promise(setImmediate);
    }
    const header = getElementById('chat-room-title');
    const size = getElementById('chat-room-size');
    assert.equal(size.hidden, true);
    assert.equal(element('title-form').hidden, false);
    element('title-input').value = '주말 모임';
    element('alias-input').value = '  내가 보는 이름  ';
    await submit('alias');
    assert.equal(header.textContent, '내가 보는 이름');
    assert.equal(size.hidden, false);
    assert.equal(size.textContent, '2명');
    await click('refresh');
    assert.equal(element('title-input').value, '주말 모임');
    await submit('title');
    assert.equal(header.textContent, '내가 보는 이름');
    element('alias-input').value = ' ';
    await submit('alias');
    assert.equal(header.textContent, '주말 모임');
    assert.equal(element('room-name').textContent, '주말 모임');
    assert.deepEqual(requests, [
        ['/api/chat/rooms/room-a/alias', '내가 보는 이름'],
        ['/api/chat/rooms/room-a/title', '주말 모임'],
        ['/api/chat/rooms/room-a/alias', '']
    ]);
    room.canRename = false;
    await click('refresh');
    assert.equal(element('title-form').hidden, true);
    getElementById('video-call-start').click();
    assert.equal(element('overlay').inert, true);
    await submit('title');
    assert.equal(requests.length, 3);
});

test('closing the details panel while refreshing still updates the room header', async () => {
    let resolveRead;
    const {element, getElementById, click} = await openRoom(path => {
        if (path.endsWith('/images')) return {body: {images: []}};
        return new Promise(resolve => { resolveRead = resolve; });
    });
    await click('close');
    resolveRead({body: {...details, name: '새 공통 제목', showParticipantCount: true, participantCount: 2}});
    await new Promise(setImmediate);
    assert.equal(getElementById('chat-room-title').textContent, '새 공통 제목');
    assert.equal(getElementById('chat-room-size').textContent, '2명');
    assert.equal(element('members').children.length, 0);
    assert.equal(element('names').hidden, true);
});

test('paginates images without duplicates and opens the shared swipe preview', async () => {
    const older = {id: 20, messageId: 'older', imgSrc: 'https://example.test/older.png'};
    const {element, click, previews} = await openRoom(path => {
        if (path.endsWith('/details')) return {body: details};
        if (path.includes('cursor=24')) return {body: {images: [photo, older], nextCursor: null}};
        return {body: {images: [photo], nextCursor: 24}};
    });
    assert.equal(element('more').hidden, false);
    await click('more');
    assert.equal(element('more').hidden, true);
    element('images').children[1].click();
    assert.deepEqual(previews, [{sources: [photo.imgSrc, older.imgSrc], index: 1}]);
});

test('access denial clears previously loaded participants and photos', async () => {
    let denied = false;
    const {element, click} = await openRoom(path => denied ? {status: 403}
        : {body: path.endsWith('/details') ? details : {images: [photo]}});
    assert.equal(element('members').children.length, 2);
    assert.equal(element('images').children.length, 1);
    denied = true;
    await click('refresh');
    assert.equal(element('members').children.length, 0);
    assert.equal(element('images').children.length, 0);
    assert.ok(element('members-status').textContent);
});

test('poll votes use the encoded room, accept 204 and never replay on throttling', async () => {
    const requests = [];
    const api = roomApi({
        document: {getElementById: () => ({value: 'one/two'})},
        fetch: async (url, options) => {
            requests.push([url, options.method, JSON.parse(options.body)]);
            if (requests.length === 1) return new Response(null, {status: 204});
            return Response.json({message: '잠시 기다리세요.'}, {status: 429, headers: {'Retry-After': '1'}});
        }
    });
    const vote = optionIndex => api.polls('/8/vote', {method: 'PUT', jsonBody: {optionIndex}});
    await vote(0);
    await assert.rejects(vote(1), /잠시 기다리세요/);
    assert.deepEqual(requests, [0, 1].map(optionIndex => ['/api/chat/rooms/one%2Ftwo/polls/8/vote', 'PUT', {optionIndex}]));
});

test('chat batches duplicate links but rechecks board access on the next request', async () => {
    const requests = [];
    const window = {
        document: {getElementById: () => ({value: 'team'}), createElement: tag => new TemplateElement(tag)},
        fetch: async url => {
            const ids = new URL(url, 'https://example.test').searchParams.get('ids').split(',');
            requests.push(ids);
            return Response.json(requests.length === 1 ? [{boardId: 7, author: '회원'}] : []);
        }
    };
    const previews = createChatPreviews(withCore(window));
    const links = [7, 7, 9].map(id => previews.card(id));
    await new Promise(setImmediate);
    assert.match(links[0].textContent, /회원님의 게시글/);
    assert.equal(links[1].textContent, links[0].textContent);
    assert.equal(links[2].getAttribute('href'), null);
    const later = previews.card(7);
    await new Promise(setImmediate);
    assert.equal(later.getAttribute('href'), null);
    assert.deepEqual(requests, [['7', '9'], ['7']]);
});
