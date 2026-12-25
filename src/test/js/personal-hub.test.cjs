const {test} = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const {join} = require('node:path');
const vm = require('node:vm');

const sections = readFileSync(join(__dirname, '../../main/resources/static/js/search/sections.js'), 'utf8');
const script = sections + '\n' + readFileSync(join(__dirname, '../../main/resources/static/js/board/personal-hub.js'), 'utf8');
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
    const results = new Element();
    const requests = [];
    const links = [];
    hub.open = false;
    hub.querySelector = selector => ({'[aria-live]': results})[selector];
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
    return {toggle, requests, results, links};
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

test('home limits recent items and keeps media and group details in their own screens', async () => {
    const {toggle, results, links} = openFeed(url => response([{items: url.startsWith('/api/member/')
        ? ['TODAY', 'MEMO', 'MEMO', 'MEMO'].map((type, id) => ({type, id, label: '메모' + id}))
        : [{type:'VIDEO', id:7, label:'영상'}, {type:'TASK', id:2, label:'그룹'}]}]));
    toggle();
    await settle();
    assert.match(results.textContent, /주요 일정.*최근 활동/);
    assert.doesNotMatch(results.textContent, /메모3|영상|그룹/);
    assert.equal(links.length, 3);
});

test('collapsing the hub cancels both in-flight requests', () => {
    const {toggle, requests} = openFeed();
    toggle();
    toggle();
    assert.equal(requests.length, 2);
    assert.ok(requests.every(request => request.signal.aborted));
});

test('scoped searches encode the term and contact only the required source', async () => {
    const paths = [];
    const api = vm.runInNewContext(sections + '\nSearchSections;', {
        URLSearchParams, fetch: async url => { paths.push(url); return response([]); }
    });
    await api.load('C++ & Java', 'ALL');
    await api.load('메모', 'MEMO');
    await api.load('word', 'CHAT');
    assert.deepEqual(paths, [
        '/api/member/hub?query=C%2B%2B+%26+Java', '/api/studio/discover?query=C%2B%2B+%26+Java',
        '/api/member/hub?query=%EB%A9%94%EB%AA%A8&scope=MEMO', '/api/studio/discover?query=word&scope=CHAT'
    ]);
});

test('a failed source keeps the other sections and their encoded links visible', async () => {
    const {toggle, results, links} = openFeed(url => url.startsWith('/api/member/') ? {ok: false} : response([
        {title: '대화', items: [{type: 'CHAT', id: 'a&b', messageId: 'x/y', label: '답장', detail: '원문 보기'}]},
        {title: '모임', items: [{type: 'MEETING', id: 'a&b', messageId: '7', label: '독서', detail: '오늘'}]}
    ]));
    toggle();
    await settle();
    assert.match(results.textContent, /일부 항목.*주요 일정독서약속 · 오늘.*최근 활동답장답장 · 원문 보기/);
    assert.deepEqual(links.map(link => link.href), [
        '/studio?room=a%26b&meeting=7#rooms', '/chat/chatRoom?roomId=a%26b&messageId=x%2Fy'
    ]);
});

test('member search keeps typed text when switching scopes and ignores late results', async () => {
    const input = Object.assign(new Element(), {value: 'old', maxLength: 255});
    const results = Object.assign(new Element(), {classList: {add() {}}});
    const more = new Element();
    const link = {dataset: {scope: 'BOARD'}};
    const form = new Element();
    form.elements = {scope: {value: 'MEMBER'}};
    form.querySelectorAll = () => [link];
    const requests = [];
    let submit, address;
    const page = readFileSync(join(__dirname, '../../main/resources/static/js/search/page.js'), 'utf8');
    vm.runInNewContext(page, {
        document: {
            getElementById: id => ({'search-form': form, 'search-query': input, 'search-results': results,
                'member-search-more': more})[id],
            createElement: () => new Element()
        },
        history: {replaceState: (_, __, url) => address = url},
        URLSearchParams, AbortController,
        setTimeout(callback) { submit = callback; },
        clearTimeout() {},
        fetch: (url, {signal}) => new Promise(resolve => requests.push({url, signal, resolve}))
    });
    input.value = ' C++ & Java ';
    input.dispatchEvent(new Event('input'));
    assert.equal(link.href, '/search?scope=BOARD&query=C%2B%2B+%26+Java');
    assert.ok(requests[0].signal.aborted);
    submit();
    assert.equal(address, '/search?scope=MEMBER&query=C%2B%2B+%26+Java');
    assert.equal(requests[1].url, '/api/member/search?name=C%2B%2B+%26+Java');
    requests[1].resolve(response({result: 10, list: [{id: 9, name: 'new'}], nextBeforeId: 9}));
    await settle();
    requests[0].resolve(response({result: 1, list: []}));
    await settle();
    assert.equal(results.children[0].href, '/member/search/detail?id=9');
    assert.equal(results.textContent, 'new');
    assert.equal(more.hidden, false);
    more.dispatchEvent(new Event('click'));
    more.dispatchEvent(new Event('click'));
    assert.equal(requests.length, 3);
    assert.equal(requests[2].url, '/api/member/search?name=C%2B%2B+%26+Java&beforeId=9');
    requests[2].resolve({ok: false});
    await settle();
    assert.equal(results.textContent, 'new');
    assert.equal(more.disabled, false);
    more.dispatchEvent(new Event('click'));
    requests[3].resolve(response({result: 10, list: [{id: 2, name: 'older'}], nextBeforeId: null}));
    await settle();
    assert.equal(results.textContent, 'newolder');
    assert.equal(more.hidden, true);
    input.value = '';
    input.dispatchEvent(new Event('input'));
    submit();
    assert.equal(results.textContent, '검색어를 입력해 주세요.');
    assert.equal(requests.length, 4);
});
