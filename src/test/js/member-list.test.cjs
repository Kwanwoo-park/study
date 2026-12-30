const {test} = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const {join} = require('node:path');
const vm = require('node:vm');
const {installTemplates, TemplateElement} = require('./template-fixture.cjs');

const {startMemberList} = require('../../main/resources/static/js/member/list.mjs');
const {toggleMemberFollow} = require('../../main/resources/static/js/follow/actions.mjs');

function loadPage(mode, fetch) {
    const list = new TemplateElement('ul');
    const dataset = mode === 'favorite' ? {boardId: '42'} : {mode, targetEmail: 'a+b@example.test'};
    const main = new TemplateElement('main');
    main.dataset = dataset;
    main.append(list);
    Object.assign(list, {scrollTop: 100, clientHeight: 100, scrollHeight: 200});
    const alerts = [];
    const document = {
        querySelector: selector => selector === '[data-member-list]' ? list : null,
        createElement: tag => new TemplateElement(tag)
    };
    installTemplates(document);
    const page = vm.createContext({document, fetch, AbortController, alert: msg => alerts.push(msg)});
    page.window = page;
    for (const script of ['core/client', 'core/ui']) {
        vm.runInContext(readFileSync(join(__dirname, '../../main/resources/static/js', script + '.js'), 'utf8'), page);
    }
    startMemberList(page);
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
    assert.equal(list.children[0].querySelector('[data-action]'), null);
    const more = list.querySelector('.page-more').querySelector('button');
    assert.equal(more.textContent, '회원 더 보기');
    more.dispatchEvent(new Event('click'));
    await settle();
    assert.equal(more.textContent, '회원 다시 불러오기');
    more.dispatchEvent(new Event('click'));
    await settle();
    scroll();
    assert.equal(alerts.length, 0);
    assert.deepEqual(requests, [0, 1, 1].map(cursor =>
        '/api/follow/following?email=a%2Bb%40example.test&cursor=' + cursor + '&limit=10'));
    assert.equal(list.children.length, 2);
    const row = list.children[1];
    assert.equal(row.querySelector('[data-member-index]').textContent, '2');
    const name = row.querySelector('[data-member-name]');
    assert.equal(name.textContent, '<저자>');
    assert.equal(name.href, '/member/search/detail?email=a%2Bb%40example.test');
    assert.equal(row.querySelector('[data-member-avatar]').src, author.profile);
    assert.equal(row.querySelector('[data-action]').dataset.following, 'true');
    assert.equal(row.querySelector('[data-action]').textContent, '팔로우 취소');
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
    const button = list.children[0].querySelector('[data-action]');
    assert.equal(button.dataset.following, 'false');
    assert.equal(button.dataset.email, author.email);
    assert.equal(button.textContent, '팔로우');
    assert.equal(list.children[1].querySelector('[data-action]'), null);
});

test('a follow button uses its state for requests even if its label changes', async () => {
    const methods = [];
    const scope = {
        fetch: async (url, options) => {
            methods.push(options.method);
            return {ok: true, json: async () => ({result: 1})};
        }
    };
    vm.runInNewContext(readFileSync('src/main/resources/static/js/core/client.js', 'utf8'), scope);
    const button = {dataset: {email: author.email, following: 'true'}, textContent: '팔로우 취소'};

    await toggleMemberFollow(button, scope);
    assert.equal(button.dataset.following, 'false');
    assert.equal(button.textContent, '팔로우');
    await toggleMemberFollow(button, scope);
    assert.equal(button.dataset.following, 'true');
    assert.equal(button.textContent, '팔로우 취소');
    assert.deepEqual(methods, ['DELETE', 'POST']);
});
