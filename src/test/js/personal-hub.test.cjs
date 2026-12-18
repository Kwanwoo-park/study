const {test} = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const {join} = require('node:path');
const vm = require('node:vm');

const script = readFileSync(join(__dirname, '../../main/resources/static/js/board/personal-hub.js'), 'utf8');
const settle = () => new Promise(setImmediate);
const response = sections => ({ok: true, json: async () => sections});

class Element extends EventTarget {
    children = [];
    append(...nodes) { this.children.push(...nodes); }
    replaceChildren(...nodes) { this.children = nodes; }
    set textContent(text) { this.replaceChildren(text); }
    get textContent() { return this.children.map(node => node.textContent ?? node).join(''); }
}

function openFeed(respond = () => response([])) {
    const hub = new Element();
    const form = new Element();
    const input = {value: ''};
    const results = new Element();
    const requests = [];
    const links = [];
    hub.open = false;
    hub.querySelector = selector => ({form, '[aria-live]': results})[selector];
    form.querySelector = () => input;
    const document = {
        getElementById: id => id === 'personal-hub' ? hub : null,
        createElement(tag) {
            const node = new Element();
            if (tag === 'a') links.push(node);
            return node;
        }
    };
    function fetch(url, options) {
        requests.push({url, ...options});
        return respond(url);
    }
    vm.runInNewContext(script, {document, fetch, URLSearchParams, AbortController});
    function toggle() {
        hub.open = !hub.open;
        hub.dispatchEvent(new Event('toggle'));
    }
    return {toggle, requests, form, input, results, links};
}

test('the collapsed hub waits for the first expansion and reloads on re-open', async () => {
    const {toggle, requests, results} = openFeed();
    assert.equal(requests.length, 0);
    toggle();
    await settle();
    assert.deepEqual(requests.map(r => r.url), ['/api/member/hub?query=', '/api/studio/discover?query=']);
    assert.equal(results.textContent, '지금 이어서 할 작업이 없어요.');
    toggle();
    assert.equal(requests.length, 2);
    toggle();
    assert.equal(requests.length, 4);
});

test('collapsing the hub cancels both in-flight requests', () => {
    const {toggle, requests} = openFeed();
    toggle();
    toggle();
    assert.equal(requests.length, 2);
    assert.ok(requests.every(request => request.signal.aborted));
});

test('search ignores late responses and reset returns to today', async () => {
    const pending = Promise.withResolvers();
    const {toggle, requests, form, input, results} = openFeed(url =>
        url.endsWith('query=') ? pending.promise : response([]));
    toggle();
    input.value = ' C++ & Java ';
    assert.equal(form.dispatchEvent(new Event('submit', {cancelable: true})), false);
    await settle();
    assert.ok(requests[0].signal.aborted && requests[1].signal.aborted);
    assert.equal(requests[2].url, '/api/member/hub?query=C%2B%2B+%26+Java');
    assert.equal(requests[3].url, '/api/studio/discover?query=C%2B%2B+%26+Java');
    pending.resolve(response([]));
    await settle();
    assert.equal(results.textContent, '일치하는 기록이 없어요.');
    form.dispatchEvent(new Event('reset'));
    await settle();
    assert.equal(results.textContent, '지금 이어서 할 작업이 없어요.');
});

test('a failed source keeps the other sections and their encoded links visible', async () => {
    const {toggle, results, links} = openFeed(url => url.startsWith('/api/member/') ? {ok: false} : response([
        {title: '대화', items: [{type: 'CHAT', id: 'a&b', messageId: 'x/y', label: '답장', detail: '원문 보기'}]},
        {title: '모임', items: [{type: 'ROOM', id: 'a&b', label: '독서', detail: '오늘'}]}
    ]));
    toggle();
    await settle();
    assert.match(results.textContent, /일부 항목.*대화답장원문 보기.*모임독서오늘/);
    assert.deepEqual(links.map(link => link.href), [
        '/chat/chatRoom?roomId=a%26b&messageId=x%2Fy', '/studio?room=a%26b#rooms'
    ]);
});
