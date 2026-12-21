const {test} = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const {join} = require('node:path');
const vm = require('node:vm');

const scripts = ['common/calendar', 'studio/kit', 'studio/organizer', 'studio/work'].map(name =>
    readFileSync(join(__dirname, '../../main/resources/static/js', name + '.js'), 'utf8'));
const settle = () => new Promise(setImmediate);

class Element extends EventTarget {
    children = [];
    dataset = {};
    value = '';
    constructor(tag) { super(); this.tag = tag; }
    setAttribute(name, value) { this[name] = String(value); }
    removeAttribute(name) { delete this[name]; }
    append(...nodes) { this.children.push(...nodes); }
    replaceChildren(...nodes) { this.children = nodes; }
    get textContent() { return this.children.map(n => n.textContent ?? n).join(''); }
    set textContent(value) { this.replaceChildren(value); }
    contains() { return false; }
    querySelector() { return null; }
    all() { return [this, ...this.children.flatMap(n => n instanceof Element ? n.all() : [])]; }
}

function workspace(hash, search, respond) {
    const root = new Element('main');
    const nav = ['today', 'month', 'tasks', 'rooms', 'folders', 'quiet'].map(key =>
        Object.assign(new Element('a'), {hash: '#' + key}));
    const requests = [];
    const location = {hash, search};
    const document = {
        querySelector: selector => selector === '#workspace' ? root : null,
        querySelectorAll: () => nav,
        createElement: tag => new Element(tag)
    };
    const context = vm.createContext({
        location, document, URLSearchParams, clearInterval,
        async fetch(url, options) {
            requests.push(url);
            return Response.json(await respond(url, options));
        }
    });
    context.window = context;
    context.addEventListener = (event, fn) => { context[event] = fn; };
    scripts.forEach(script => vm.runInContext(script, context));
    return {
        root, requests,
        current: () => nav.filter(a => a['aria-current']).map(a => a.hash),
        selected: () => root.all().find(a => a['aria-current'] === 'page')?.href,
        go(next) { location.hash = next; return context.hashchange(); }
    };
}

test('monthly and weekly views keep the selected date across a month boundary', async () => {
    const page = workspace('#month', '?date=2028-02-28', url => ({month: url.slice(-7), entries: []}));
    await settle();
    page.root.all().find(n => n.dataset.day === '2028-02-29').onclick();
    await page.go('#week');
    assert.deepEqual(page.current(), ['#month']);
    assert.equal(page.selected(), '#week');
    assert.deepEqual(page.requests.slice(-2), ['/api/studio/month/2028-02', '/api/studio/month/2028-03']);
    await page.go('#month');
    assert.equal(page.root.all().find(n => n['aria-pressed'] === 'true').dataset.day, '2028-02-29');
});

test('archive filters locally, removes the selected bookmark and groups memo trash under notes', async () => {
    const posts = [{id: 1, folder: '공부', text: '강의'}, {id: 2, folder: '', text: '여행'}];
    const page = workspace('#folders', '', (url, options) => {
        if (url === '/api/organizer/bookmarks') return posts;
        if (url === '/api/board/bookmarks/2' && options.method === 'DELETE') {
            posts.pop();
            return {saved: false};
        }
        if (url === '/api/organizer') return {trash: []};
        return [];
    });
    await settle();
    const filter = page.root.all().find(n => n['aria-label'] === '저장 폴더');
    filter.value = '1';
    filter.onchange();
    assert.doesNotMatch(page.root.textContent, /강의/);
    assert.match(page.root.textContent, /여행/);
    assert.deepEqual(page.requests, ['/api/organizer/bookmarks']);
    await page.root.all().find(n => n.textContent === '저장 취소').onclick({preventDefault() {}});
    assert.match(page.root.textContent, /강의/);
    assert.doesNotMatch(page.root.textContent, /여행/);
    for (const tab of ['#saved', '#posts', '#notes', '#trash']) {
        await page.go(tab);
        assert.deepEqual(page.current(), ['#folders']);
        assert.equal(page.selected(), tab === '#trash' ? '#notes' : tab);
    }
    assert.match(page.root.textContent, /휴지통이 비어/);
});

test('room settings keep the selected room and embedded mode, and show only its reservations', async () => {
    const page = workspace('#chat', '?room=team&embedded=1', url => ({
        '/api/organizer/rooms': [{roomId: 'team', name: '팀', placement: 'NORMAL'}],
        '/api/organizer': {pending: [{roomId: 'team', body: '팀 회의'}, {roomId: 'other', body: '다른 예약'}]},
        '/api/organizer/rooms/team': {messages: []}
    })[url]);
    await settle();
    assert.deepEqual(page.current(), ['#rooms']);
    assert.match(page.root.textContent, /팀 회의/);
    assert.doesNotMatch(page.root.textContent, /다른 예약/);
    assert.equal(page.root.all().find(n => n.textContent === '약속').href, '/studio?room=team&embedded=1&section=meetings#rooms');
    assert.equal(page.selected(), '/studio?room=team&embedded=1#chat');
});

test('a slow archive response cannot replace the newly selected view', async () => {
    const slow = Promise.withResolvers();
    const page = workspace('#folders', '', url => url.endsWith('/bookmarks') ? slow.promise : {quiet: {}});
    await page.go('#quiet');
    slow.resolve([{id: 3, text: '느린 결과'}]);
    await settle();
    assert.deepEqual(page.current(), ['#quiet']);
    assert.match(page.root.textContent, /방해 금지/);
    assert.doesNotMatch(page.root.textContent, /느린 결과/);
});
