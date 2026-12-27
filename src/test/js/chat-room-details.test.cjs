const {test} = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const {join} = require('node:path');
const vm = require('node:vm');
const script = readFileSync(join(__dirname, '../../main/resources/static/js/chat/room-details.js'), 'utf8');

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
    vm.runInNewContext(script, {
        document: {body: new Element(), getElementById, createElement: () => new Element(), addEventListener() {}},
        window, URL, AbortController, clearTimeout,
        fetch: async path => {
            const {status = 200, body} = reply(path);
            return {status, ok: status === 200, json: async () => body};
        },
    });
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
