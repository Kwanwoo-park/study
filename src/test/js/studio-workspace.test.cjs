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

function workspace(hash, search, respond, admin = false) {
    const root = new Element('main');
    const nav = ['today', 'month', 'tasks', 'rooms', 'folders', 'quiet'].map(key =>
        Object.assign(new Element('a'), {hash: '#' + key}));
    const requests = [];
    const location = {hash, search, replace: url => location.redirect = url};
    const records = new Element("div");
    const document = {
        querySelector: selector => ({'#workspace': root, '#month-records': records, '[data-admin-console]': admin})[selector],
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
        root, requests, records, location,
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
    const posts = [{id: 1, folder: '공부', text: '강의', thumbnailUrl:'/img/first.webp'}, {id: 2, folder: '', text: '여행'}];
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
    assert.deepEqual(page.root.all().filter(n => n.tag === 'img').map(img => img.src), ['/img/first.webp']);
    assert.ok(page.root.all().some(n => n.href === '/collection'));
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

test('an admin opening a legacy trace goes directly to the console without loading studio data', () => {
    const page = workspace('#ops', '?trace=example-id&embedded=1', assert.fail, true);
    assert.equal(page.location.redirect, '/admin/operations?trace=example-id');
    assert.deepEqual(page.requests, []);
});

test('monthly review opens before the calendar and keeps its record links in the month view only', async () => {
    const page = workspace('#month', '?date=2028-02-26&review=1', url => ({month: url.slice(-7), entries: []}));
    await settle();
    assert.equal(page.records.hidden, false);
    assert.equal(page.root.children[1].tag, 'details');
    assert.equal(page.root.children[1].open, true);
    await page.go('#week');
    assert.equal(page.records.hidden, true);
});

test('old workspace URLs resolve to the integrated pages without an extra history entry', () => {
    for (const [tab, target] of Object.entries({tasks:'/todo',focus:'/todo#focus',collection:'/collection',reports:'/bug-report#history'})) {
        const page = workspace('#' + tab, '', () => assert.fail('unexpected request'));
        assert.equal(page.location.redirect, target);
    }
});

function tasks(hash, respond) {
    const location = {hash};
    const personal = new Element('div');
    const tools = new Element('section');
    const tabs = ['#personal', '#group', '#focus'].map(hash => Object.assign(new Element('a'), {hash}));
    const document = {
        querySelectorAll: () => tabs,
        getElementById: id => ({'personal-tasks':personal, 'task-tools':tools})[id],
        createElement: tag => new Element(tag)
    };
    const context = vm.createContext({
        location, document, URLSearchParams, clearInterval,
        fetch: async (url, options) => Response.json(await respond(url, options))
    });
    context.window = context;
    context.addEventListener = (event, fn) => { context[event] = fn; };
    vm.runInContext(scripts[1], context);
    vm.runInContext(readFileSync(join(__dirname, '../../main/resources/static/js/todo/workspace.js'), 'utf8'), context);
    return {
        personal, tools, location,
        current: () => tabs.find(t => t['aria-current'])?.hash,
        go(next) { location.hash = next; return context.hashchange(); }
    };
}

test('assigned work links to its own room, while the timer offers both types of task', async () => {
    const targets = [
        {kind:'TODO', id:3, minutes:10, title:'개인 자료'},
        {kind:'TASK', id:3, minutes:5, title:'공동 작업', room:'team_a'}
    ];
    const requests = [];
    const page = tasks('#group', (url, options) => {
        requests.push([url, options.method]);
        if (url.endsWith('/targets')) return targets;
        if (url.endsWith('/token')) return {token:'test'};
        return {remaining:0, today:15, week:15};
    });
    await settle();
    assert.equal(page.current(), '#group');
    assert.equal(page.personal.hidden, true);
    assert.doesNotMatch(page.tools.textContent, /개인 자료/);
    const assigned = page.tools.all().find(n => n.textContent === '공동 작업');
    assert.equal(assigned.href, '/studio?room=team_a&task=3#rooms');
    await page.tools.all().find(n => n.textContent === '25분 집중').onclick({preventDefault() {}});
    assert.deepEqual(requests.at(-1), ['/api/studio/focus/target?minutes=25&kind=TASK&id=3', 'POST']);
    assert.equal(page.location.hash, 'focus');
    await page.go('#focus');
    assert.equal(page.current(), '#focus');
    assert.deepEqual(page.tools.all().filter(n => n.tag === 'option').map(n => n.value), ['', 'TODO-3', 'TASK-3']);
    assert.match(page.tools.textContent, /25:00/);
    await page.go('#personal');
    assert.equal(page.personal.hidden, false);
    assert.equal(page.tools.hidden, true);
    assert.equal(page.tools.textContent, '');
});

test('a late focus response cannot start a timer after leaving the tab', async () => {
    const slow = Promise.withResolvers();
    const page = tasks('#focus', url => url.endsWith('/targets') ? [] : slow.promise);
    await page.go('#group');
    slow.resolve({remaining:4000});
    await settle();
    assert.equal(page.current(), '#group');
    assert.match(page.tools.textContent, /배정된 그룹 할 일이 없습니다/);
});

function studioPanel(name, elements, respond) {
    const requests = [];
    const document = Object.assign(new EventTarget(), {
        querySelector: selector => elements[selector],
        querySelectorAll: () => [],
        getElementById: id => elements[id],
        createElement: tag => new Element(tag)
    });
    const context = vm.createContext({
        document, location: {search:''}, URLSearchParams, AbortController, performance,
        addEventListener() {}, setInterval() {},
        async fetch(url) {
            requests.push(url);
            return Response.json(respond(url));
        }
    });
    context.window = context;
    vm.runInContext(scripts[1], context);
    vm.runInContext(readFileSync(join(__dirname, '../../main/resources/static/js/studio', name + '.js'), 'utf8'), context);
    return {requests, context};
}

test('recommendations keep playback, scene notes and sharing with a compact library', async () => {
    const screen = new Element('section');
    screen.dataset.videoId = '9';
    const catalog = new Element('div');
    const actions = new Element('section');
    const {requests, context} = studioPanel('videos', {
        '.video-screen[data-video-id]':screen, '#video-discover':catalog, 'video-social':actions
    }, url => url.endsWith('/categories') ? ['과학'] : [{id:9, elapsed:37, finished:false}]);
    let position = 0;
    context.studyVideo.attach({seek(seconds) { position = seconds; }});
    await settle();
    assert.equal(position, 37);
    const order = catalog.all().find(n => n['aria-label'] === '정렬');
    assert.deepEqual(order.children.map(n => n.value), ['latest', 'resume', 'history']);
    assert.match(actions.textContent, /이 장면 기록.*채팅 공유/);
    assert.doesNotMatch(actions.textContent, /좋아요|댓글|재생목록/);
    assert.deepEqual(requests, ['/api/studio/videos/categories', '/api/studio/videos?ids=9']);
});

test('the roof keeps photo controls, spectating and owned decorations without the old games or shop', async () => {
    const open = new Element('button');
    const panel = new Element('div');
    panel.hidden = true;
    const profile = {
        level:2, badge:'', titles:[], visits:[], tiles:'0000',
        quests:['연습', '친구', '협동 보스', '출석'].map(name => ({name, ready:true})),
        shop:['장식', '가', '나', '다', '분수'].map((icon, i) => ({icon, owned:i === 0 || i === 4}))
    };
    const {requests} = studioPanel('roof', {'roof-more':open, 'roof-extra':panel},
        url => url.endsWith('/guests') ? [] : profile);
    open.onclick();
    await settle();
    assert.match(panel.textContent, /관전.*단체 사진.*출석.*장식 착용/);
    assert.doesNotMatch(panel.textContent, /낚시|도감|보스|시즌|상점|코인/);
    await panel.all().find(n => n.textContent === '내 정원').onclick({preventDefault() {}});
    await settle();
    const props = panel.all().find(n => n['aria-label'] === '배치할 소품');
    assert.deepEqual(props.children.map(n => n.value), ['0', '4']);
    assert.deepEqual(requests, ['/api/studio/roof', '/api/studio/roof', '/api/studio/roof/guests']);
});
