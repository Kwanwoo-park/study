const {test} = require('node:test');
const assert = require('node:assert/strict');
const {roomApi, withCore} = require('./chat-room-fixture.cjs');
const {bindRoomDetails} = require('../../main/resources/static/js/chat/room-details.mjs');
const {createChatPreviews} = require('../../main/resources/static/js/chat/previews.mjs');
const {TemplateElement} = require('./template-fixture.cjs');

class Element extends EventTarget {
    children = [];
    classList = {add() {}, toggle() {}};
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
        fetch: async path => {
            const {status = 200, body} = reply(path);
            return {status, ok: status === 200, json: async () => body};
        },
    });
    bindRoomDetails(window, roomApi(window), {refresh() {}, close() {}});
    async function click(name) {
        element(name).click();
        await new Promise(setImmediate);
    }
    await click('open');
    return {element, click, previews};
}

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
