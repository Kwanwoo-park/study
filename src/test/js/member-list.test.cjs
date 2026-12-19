const {test} = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const {join} = require('node:path');
const vm = require('node:vm');

function loadPage(mode, fetch) {
    const list = new EventTarget();
    Object.assign(list, {
        children: [], scrollTop: 100, clientHeight: 100, scrollHeight: 200,
        replaceChildren() { this.children = []; },
        append(...rows) { this.children.push(...rows); }
    });
    const alerts = [];
    const window = new EventTarget();
    const document = {
        querySelector: () => ({dataset: {mode, targetEmail: 'a+b@example.test', boardId: '42'}}),
        getElementById: () => list,
        createElement: () => ({})
    };
    const page = vm.createContext({window, document, fetch, AbortController, alert: msg => alerts.push(msg)});
    const entry = mode === 'favorite' ? 'favorite/list' : 'follow/follow';
    for (const script of ['common/format', 'member/list', entry]) {
        vm.runInContext(readFileSync(join(__dirname, '../../main/resources/static/js', script + '.js'), 'utf8'), page);
    }
    window.dispatchEvent(new Event('load'));
    return {list, alerts, scroll: () => list.dispatchEvent(new Event('scroll'))};
}

const settle = () => new Promise(setImmediate);
const viewer = {email: 'me@example.test', name: '나', profile: '/me'};
const author = {email: 'a+b@example.test', name: '<저자>', profile: '/img?a="a"'};

test('following list keeps the cursor through a failure and numbers the retry once', async () => {
    const requests = [];
    const {list, alerts, scroll} = loadPage('following', url => {
        requests.push(url);
        const first = requests.length === 1;
        return {ok: requests.length !== 2, json: async () => ({
            email: viewer.email, result: 10, nextCursor: first ? 2 : 0,
            following: [{id: 9, following: first ? viewer : author}], follow: {9: true}
        })};
    });
    scroll();
    await settle();
    assert.doesNotMatch(list.children[0].innerHTML, /data-action="follow"/);
    scroll();
    await settle();
    scroll();
    await settle();
    scroll();
    assert.equal(alerts.length, 1);
    assert.deepEqual(requests, [0, 1, 1].map(cursor =>
        '/api/follow/following?email=a%2Bb%40example.test&cursor=' + cursor + '&limit=10'));
    assert.equal(list.children.length, 2);
    const row = list.children[1].innerHTML;
    assert.match(row, /follow-list-index">2</);
    assert.match(row, /&lt;저자&gt;/);
    assert.match(row, /a%2Bb%40example.test/);
    assert.match(row, /Unfollow/);
});

test('favorite rows read the favorite response fields and exclude the viewer follow button', async () => {
    const {list, alerts} = loadPage('favorite', url => {
        assert.equal(url, '/api/favorite/list?id=42&cursor=0&limit=10');
        return {ok: true, json: async () => ({
            email: viewer.email, result: 10, nextCursor: 0,
            list: [{id: 10, member: author}, {id: 11, member: viewer}], following: {10: false}
        })};
    });
    await settle();
    assert.deepEqual(alerts, []);
    assert.match(list.children[0].innerHTML, /data-email="a\+b@example.test">Follow</);
    assert.doesNotMatch(list.children[1].innerHTML, /data-action="follow"/);
});
