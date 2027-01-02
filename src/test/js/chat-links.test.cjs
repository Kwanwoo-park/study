const {test} = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const {join} = require('node:path');
const vm = require('node:vm');
const {TemplateElement} = require('./template-fixture.cjs');
const {withCore} = require('./chat-room-fixture.cjs');
const {createChatPreviews} = require('../../main/resources/static/js/chat/previews.mjs');

const source = readFileSync(join(__dirname, '../../main/resources/static/js/chat/message-view.js'), 'utf8');
const context = {URL};
vm.runInNewContext(source, context);
const links = text => Array.from(context.chatWebLinks(text), hit => [hit.label, hit.url.href]);

test('chat URLs keep query strings, fragments and balanced parentheses', () => {
    assert.deepEqual(links('자료 (https://example.test/wiki/A_(B)).\nWWW.example.test/path?q=1&x=2#here!'), [
        ['https://example.test/wiki/A_(B)', 'https://example.test/wiki/A_(B)'],
        ['WWW.example.test/path?q=1&x=2#here', 'https://www.example.test/path?q=1&x=2#here'],
    ]);
    const korean = 'http://example.test/한글?name=문서';
    assert.deepEqual(links('“' + korean + '”'), [[korean, encodeURI(korean)]]);
});

test('plain text, other schemes, credentials and malformed URLs are not clickable', () => {
    for (const input of [
        '안녕하세요', 'javascript:alert(1)', 'file:///tmp/note', 'data:text/html,hi', 'ftp://www.example.test',
        'https://user@example.test', 'https://@example.test', 'https:///invalid', 'http://',
        'mail@www.example.test', 'www.', 'https://example.test:99999', 'https://example.test\\other',
        'https://example.test/\u202Eevil', '<img src=x onerror=alert(1)>',
    ]) assert.deepEqual(links(input), [], input);
});

const settle = () => new Promise(setImmediate);

function chat(fetch, IntersectionObserver) {
    class Element extends TemplateElement {
        get isConnected() { return messages.contains(this); }
        querySelector(selector) { return super.querySelector(selector === 'pre.chat-message-text' ? 'pre' : selector); }
        insertBefore(node, sibling) { sibling.before(node); }
    }
    const messages = new Element('ul');
    const document = {
        createElement: tag => new Element(tag),
        getElementById: id => messages.querySelector('#' + id),
        querySelector: () => messages,
    };
    const window = withCore({document, fetch, IntersectionObserver, dispatchEvent() {},
        chatImagePreview: {normalizeSources: () => []}});
    const env = {window, document, URL, CustomEvent};
    vm.runInNewContext(source, env);
    const previews = createChatPreviews(window, 'room/1');
    const view = env.createMessageView({previews, email: 'me', getReadAt: () => ''});
    return {
        show(id, message, extra) {
            const row = view.createRow({id, type: 'TALK', member: {email: 'me'}, message, ...extra});
            messages.append(row);
            return row;
        },
        update: view.applyEvent,
    };
}

test('a visible message previews only its first URL without changing the original text', async () => {
    const requests = [];
    const image = 'data:image/png;base64,iVBORw0KGgo=';
    let intersect;
    const {show} = chat(async path => {
        if (path.startsWith('/api/studio/videos?')) return Response.json([]);
        requests.push(path);
        return Response.json({result: 10, list: [{id: 'a', url: 'https://www.example.test/doc?q=1',
            title: '<b>문서</b>', description: '<script>text</script>', image}]});
    }, class {
        constructor(callback) { intersect = callback; }
        observe() {}
        unobserve() {}
    });
    const message = '참고 www.example.test/doc?q=1#part, https://other.test';
    const row = show('a', message);
    const card = row.querySelector('.chat-web-card');
    assert.equal(card.href, 'https://www.example.test/doc?q=1#part');
    assert.equal(row.querySelectorAll('.chat-web-card').length, 1);
    assert.equal(row.querySelector('pre').querySelectorAll('a').length, 2);
    assert.equal(show('b', message, {censored: true}).querySelector('a'), null);
    assert.equal(show('c', '▶ www.example.test\n/recommendation?id=5&t=10').querySelector('.chat-web-card'), null);
    intersect([{target: card, isIntersecting: false}]);
    await settle();
    assert.deepEqual(requests, []);
    intersect([{target: card, isIntersecting: true}]);
    await settle();
    assert.deepEqual(requests, ['/api/chat/rooms/room%2F1/link-previews?ids=a']);
    assert.equal(row.querySelector('pre').textContent, message);
    assert.equal(card.querySelector('small').textContent, 'www.example.test');
    assert.equal(card.querySelector('strong').textContent, '<b>문서</b>');
    assert.equal(card.querySelector('span').textContent, '<script>text</script>');
    assert.equal(card.querySelector('img').src, image);
});

test('duplicate edit notifications keep the preview and late edits cannot restore an old link', async () => {
    let requests = 0;
    const {show, update} = chat(async () => {
        requests++;
        return Response.json({result: 10, list: []});
    });
    const row = show('one', '원문');
    const edit = {id: 'one', action: 'UPDATED', message: 'https://example.test/new', updateTime: '2027-01-02T11:30:31'};
    update(edit);
    await settle();
    const card = row.querySelector('.chat-web-card');
    assert.equal(card.href, edit.message);
    update(edit);
    update({...edit, message: 'https://example.test/old', updateTime: '2027-01-02T11:30:30'});
    await settle();
    assert.equal(row.querySelector('.chat-web-card'), card);
    assert.equal(requests, 1);
});

test('batches of at most eight keep original links on failure and reject mismatched destinations and remote images', async () => {
    const batches = [];
    const second = Promise.withResolvers();
    const url = 'https://example.test/post?q=1';
    const {show} = chat(async path => {
        batches.push(path.split('?ids=')[1]);
        if (batches.length > 1) {
            second.resolve();
            throw new Error('offline');
        }
        return Response.json({result: 10, list: [
            {id: 1, url: url + '2', title: 'wrong'},
            {id: 2, url, title: '문서', image: 'https://tracker.test/img'},
            {id: 3, url, image: 'data:image/svg+xml;base64,PHN2Zz4='},
        ]});
    });
    const cards = Array.from({length: 9}, (_, i) => show(i + 1, url).querySelector('.chat-web-card'));
    await second.promise;
    assert.deepEqual(batches, ['1,2,3,4,5,6,7,8', '9']);
    assert.ok(cards.every(card => card.href === url && !card.querySelector('img')));
    assert.equal(cards[0].firstElementChild.textContent, 'post');
    assert.equal(cards[1].firstElementChild.textContent, '문서');
    assert.equal(cards[8].querySelector('small').textContent, 'example.test');
});

test('edits and deletions discard late preview responses', async () => {
    const previous = Promise.withResolvers();
    const url = 'https://example.test/old';
    const {show, update} = chat(() => previous.promise);
    const row = show('one', url);
    const original = row.querySelector('pre');
    const old = row.querySelector('.chat-web-card');
    const removed = show('two', url);
    await settle();
    update({id: 'one', action: 'UPDATED', message: '수정된 내용'});
    update({id: 'two', action: 'DELETED_FOR_ALL'});
    previous.resolve(Response.json({result: 10, list: [{id: 'one', url, title: 'old title'}]}));
    await settle();
    assert.equal(old.firstElementChild.textContent, 'old');
    assert.equal(original.textContent, '수정된 내용');
    assert.equal(row.querySelector('.chat-web-card'), null);
    assert.equal(removed.querySelector('.chat-web-card'), null);
});
