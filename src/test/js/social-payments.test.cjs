const {test} = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const {join} = require('node:path');
const vm = require('node:vm');
const crypto = require('node:crypto');
const scripts = ['core/client.js', 'core/ui.js', 'account/moves.js', 'account/payments.js'].map(file =>
    readFileSync(join(__dirname, '../../main/resources/static/js', file), 'utf8'));

class Element {
    constructor(tag) {
        this.tag = tag;
        this.children = [];
        this.attr = {};
        this.value = '';
        this.selectedIndex = 0;
    }
    setAttribute(key, val) { this.attr[key] = val; }
    getAttribute(key) { return this.attr[key]; }
    append(...args) {
        this.children.push(...args);
        if (this.tag === 'select' && !this.value && this.children.length) this.value = this.children[0].value;
    }
    addEventListener(type, callback) { this[type] = callback; }
    focus() {}
    replaceChildren(...args) { this.children = args; }
    get textContent() { return this.children.map(node => node instanceof Element ? node.textContent : node).join(' '); }
    set textContent(value) { this.replaceChildren(value); }
    querySelectorAll(selector) {
        const tags = selector.split(', ');
        return this.children.filter(c => c instanceof Element)
            .flatMap(c => [...(tags.includes(c.tag) ? [c] : []), ...c.querySelectorAll(selector)]);
    }
    button(pattern) {
        const found = this.querySelectorAll('button').find(node => pattern.test(node.textContent));
        assert.ok(found, 'Missing ' + pattern + ' on ' + this.textContent);
        return found;
    }
}

const checking = {account: '91900001122', name: '주계좌', amount: 5000};
async function open(search, responder, accounts = [checking], stored = new Map()) {
    const root = new Element('main');
    root.dataset = {owner: '17'};
    const notice = new Element('p');
    const tab = new Element('a');
    const menu = new Element('span');
    const requests = [];
    const location = {search, reload() { this.reloaded = true; }};
    const window = {confirm: () => true};
    const context = vm.createContext({
        location, window, crypto, URLSearchParams, TextEncoder, navigator: {},
        localStorage: {
            setItem: (key, value) => stored.set(key, value),
            getItem: key => stored.get(key),
            removeItem: key => stored.delete(key)
        },
        document: {
            getElementById: id => id === 'paymentContent' ? root : notice,
            querySelector(selector) {
                if (selector === '.tools-open span') return menu;
                tab.selector = selector;
                tab.textContent = {
                    '[data-tab="received"]': '받은 후원', '[data-tab="sent"]': '보낸 후원',
                    '[data-tab="settings"]': '후원 설정', '[data-tab="splits"]': '더치페이'
                }[selector];
                return tab;
            },
            createElement: tag => new Element(tag)
        },
        async fetch(path, config) {
            const endpoint = path.slice('/api/payments/'.length);
            assert.equal(config.cache, 'no-store');
            if (config.body) {
                assert.equal(config.method, 'POST');
                assert.match(config.headers['Content-Type'], /^application\/json/);
                assert.equal(config.headers['X-XSRF-TOKEN'], 'token');
                requests.push({endpoint, body: JSON.parse(config.body)});
            }
            const data = endpoint === 'options' ? {token: 'token', accounts} :
                await responder(endpoint, config.body && JSON.parse(config.body));
            return {ok: true, json: async () => data};
        }
    });
    for (const script of scripts) vm.runInContext(script, context);
    await new Promise(resolve => setImmediate(resolve));
    assert.equal(notice.textContent, '');
    return {root, requests, window, location, tab, menu};
}

test('an unknown payment tab highlights the same received history it loads', async () => {
    const {root, tab, menu} = await open('?tab=unknown', endpoint => {
        assert.equal(endpoint, 'support?received=true&page=0');
        return {items: []};
    });
    assert.equal(tab.selector, '[data-tab="received"]');
    assert.equal(tab.getAttribute('aria-current'), 'page');
    assert.equal(menu.textContent, '받은 후원 · 메뉴');
    assert.match(root.textContent, /받은 후원/);
});

test('support presets, balance, explicit approval and lost-response retries use the same request key', async () => {
    let first = true;
    const {root, requests, window, menu} = await open('?support=4&board=12', (endpoint) => {
        if (endpoint === 'author?id=4&board=12') return {id: 4, name: '작성자'};
        if (first) { first = false; throw new Error('lost response'); }
        return {transactionId: 6, repeated: true};
    });
    assert.equal(menu.textContent, '후원하기 · 메뉴');
    assert.doesNotMatch(root.textContent, /91900001122/);
    const [amount, message] = root.querySelectorAll('input');
    amount.value = '6000';
    amount.input();
    assert.ok(root.button(/후원하기/).disabled);
    assert.match(root.textContent, /1,000원 부족/);
    root.button(/^500원$/).click();
    message.value = '감사합니다';
    const pay = root.button(/500원 후원하기/);
    window.confirm = () => false;
    await pay.click();
    assert.equal(requests.length, 0);
    window.confirm = text => text.includes('작성자') && text.includes('500원');
    await Promise.all([pay.click(), pay.click()]);
    assert.equal(requests.length, 1);
    assert.match(root.textContent, /결과를 확인하지 못했어요/);
    await pay.click();
    assert.deepEqual(requests[0], requests[1]);
    assert.deepEqual(requests[0].body, {recipient: 4, board: 12, account: checking.account,
        amount: 500, message: '감사합니다', requestKey: requests[0].body.requestKey});
    assert.match(requests[0].body.requestKey, /^[0-9a-f-]{36}$/);
    assert.match(root.textContent, /이미 처리한 후원/);
});

test('a reload recovers a pending support request without saving account or message text', async () => {
    const stored = new Map();
    async function send(lose) {
        const view = await open('?support=4', endpoint => {
            if (endpoint.startsWith('author?')) return {id: 4, name: '작성자'};
            if (lose) throw new Error('timeout');
            return {transactionId: 3, repeated: true};
        }, [checking], stored);
        view.root.querySelectorAll('input')[1].value = '비공개 메시지';
        await view.root.button(/후원하기/).click();
        return view.requests[0].body.requestKey;
    }
    const first = await send(true);
    assert.equal(stored.size, 1);
    assert.doesNotMatch(JSON.stringify([...stored]), /91900001122|비공개 메시지/);
    assert.equal(await send(false), first);
    assert.equal(stored.size, 0);
    assert.notEqual(await send(false), first);
});

test('support settings require an active checking account and only send the chosen account', async () => {
    const empty = await open('?tab=settings', () => {}, []);
    assert.match(empty.root.textContent, /계좌 만들기/);
    const {root, requests} = await open('?tab=settings', () => ({}));
    await root.button(/후원받기 켜기/).click();
    assert.deepEqual(requests, [{endpoint: 'settings', body: {enabled: true, account: checking.account}}]);
});

test('attendance only preselects candidates and the requester covers the remainder', async () => {
    const {root, requests, location} = await open('?room=study&meeting=93', path => {
        if (path === 'room?room=study&meeting=93') return {name: '스터디', meeting: '점심',
            members: [{id: 2, name: '하나', attending: true}, {id: 3, name: '둘', attending: false}]};
        if (path === 'splits') return {id: 15};
        return {items: [], more: false};
    });
    const [title, total, a, b] = root.querySelectorAll('input');
    assert.equal(title.value, '점심');
    assert.equal(a.checked, true);
    assert.equal(b.checked, false);
    total.value = '10001';
    total.input();
    assert.match(root.textContent, /5,000원/);
    assert.match(root.textContent, /5,001원/);
    b.checked = true;
    b.change();
    assert.match(root.textContent, /3,333원/);
    assert.match(root.textContent, /3,335원/);
    assert.match(root.textContent, /6,666원/);
    assert.equal(requests.length, 0);
    const send = root.button(/정산 요청하기/);
    await Promise.all([send.click(), send.click()]);
    assert.equal(requests.length, 1);
    assert.deepEqual(requests[0].body.members, [2, 3]);
    assert.equal(requests[0].body.total, 10001);
    assert.equal(requests[0].body.meeting, 93);
    assert.equal(location.href, '/account/payments?bill=15');
});

test('only an unpaid participant can submit, and the server receives the approved amount', async () => {
    const bill = {id: 5, room: 'study', title: '대관료', owner: '모임장', amount: 300, total: 900, headcount: 3};
    for (const state of [{paid: true}, {closed: true}]) {
        const done = await open('?bill=5', () => ({...bill, ...state}));
        assert.equal(done.root.querySelectorAll('button').length, 0);
    }
    const {root, requests, menu} = await open('?bill=5', () => bill);
    assert.equal(menu.textContent, '더치페이 · 메뉴');
    const pay = root.button(/300원 납부하기/);
    await Promise.all([pay.click(), pay.click()]);
    assert.deepEqual(requests, [{endpoint: 'pay', body: {bill: 5, account: checking.account, expectedAmount: 300}}]);
});

test('the organizer sees individual statuses and can remind unpaid members without initiating payments', async () => {
    const {root, requests} = await open('?bill=12', path => path.endsWith('remind') ? {count: 1} :
        {id: 12, room: 'study', title: '식비', owner: '모임장', amount: 300, total: 900, ownShare: 300,
            headcount: 3, mine: true, canRemind: true, participants: [
                {name: '가', paid: true, active: true}, {name: '나', paid: false, active: true}
            ]});
    assert.match(root.textContent, /1\/2명/);
    assert.doesNotMatch(root.textContent, /납부하기/);
    await root.button(/미납자에게 알림/).click();
    assert.deepEqual(requests, [{endpoint: 'splits/12/remind', body: {}}]);
});
