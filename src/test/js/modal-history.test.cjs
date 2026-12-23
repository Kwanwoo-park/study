const {test} = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const {join} = require('node:path');
const vm = require('node:vm');

const scripts = ['common/format', 'board/common-actions', 'board/editor', 'member/boardModal',
    'member/list', 'follow/modal', 'favorite/modal', 'comment/modal'].map(name =>
    readFileSync(join(__dirname, `../../main/resources/static/js/${name}.js`), 'utf8'));

function element(...classes) {
    const classList = new Set(classes);
    classList.remove = classList.delete;
    classList.contains = classList.has;
    classList.toggle = (name, enabled) => enabled ? classList.add(name) : classList.delete(name);
    return {
        classList, innerHTML: '', children: [], dataset: {}, addEventListener() {}, setAttribute() {},
        replaceWith(...rows) { this.children = rows; },
        append(...rows) { this.children.push(...rows); },
        replaceChildren(...rows) { this.children = rows; }
    };
}

function createPage(url, state = null, deleteResponse) {
    const location = new URL(url, 'https://example.test');
    const entries = [{url: location.href, state}];
    const listeners = [];
    const elements = new Map();
    const requested = [];
    const reloads = [];
    const messages = [];
    let index = 0;
    let comment;
    let replacements = 0;

    const history = {
        get state() { return entries[index].state; },
        pushState(newState, _, newUrl = location.href) {
            location.href = new URL(newUrl, location).href;
            entries.splice(++index, entries.length, {url: location.href, state: newState});
        },
        replaceState(newState, _, newUrl = location.href) {
            location.href = new URL(newUrl, location).href;
            entries[index] = {url: location.href, state: newState};
            replacements++;
        },
        back() {
            const entry = entries[--index];
            location.href = entry.url;
            listeners.forEach(listener => listener({state: entry.state}));
        },
    };
    location.reload = () => reloads.push({url: location.href, state: history.state});
    const document = {
        body: element(),
        createElement: () => element(),
        getElementById(id) {
            if (!elements.has(id)) elements.set(id, element('hidden'));
            return elements.get(id);
        },
    };
    const window = vm.createContext({
        AbortController, history, document, location,
        addEventListener(name, listener) { if (name === 'popstate') listeners.push(listener); },
        preloadAdjacentImages() {}, initBoardContent() {},
        createCommentPanel() {
            return {open(boardId, returnUrl) { comment = {boardId, returnUrl}; }, close() { comment = null; }};
        },
        fetch: async (path, options) => {
            const request = new URL(path, location);
            requested.push(request.pathname);
            if (request.pathname === '/api/board/view/delete') {
                assert.equal(options.method, 'DELETE');
                return deleteResponse;
            }
            if (request.pathname === '/api/favorite/list') return {ok: true, json: async () => ({result: 10, list: [], nextCursor: 0})};
            const board = {id: Number(request.searchParams.get('id')), img: [], registerTime: '2026-12-06',
                member: {email: 'author@example.test', name: 'Author'}, content: 'Post'};
            return {json: async () => ({result: 10, board})};
        },
        alert(message) {
            if (!deleteResponse) assert.fail(message);
            messages.push(message);
        },
    });
    window.window = window;
    scripts.forEach(script => vm.runInContext(script, window));
    if (location.pathname.startsWith('/member/')) window.initMemberBoardModal();
    window.initFavoriteModal();
    window.initCommentModal();
    return {window, history, location, requested, reloads, messages, comment: () => comment, replacements: () => replacements,
        visible: id => !document.getElementById(id).classList.contains('hidden'),
        restore: snapshot => listeners.forEach(listener => listener({state: snapshot}))};
}

test('deleting from a profile modal clears its history state before refreshing the profile', async () => {
    const url = '/member/search/detail?email=author%40example.test#posts';
    const result = {ok: false, json: async () => ({result: -404})};
    const page = createPage(url, null, result);
    await page.window.openBoardModal(8);

    await page.window.fnDeleteModal(8);
    assert.equal(page.visible('boardModal'), true);
    assert.equal(page.history.state.boardId, 8);
    assert.deepEqual(page.reloads, []);
    assert.deepEqual(page.messages, ['다시 시도하여주십시오']);

    result.ok = true;
    result.json = async () => ({result: 1, email: 'author@example.test'});
    await page.window.fnDeleteModal(8);
    assert.equal(page.visible('boardModal'), false);
    assert.equal(page.history.state, null);
    assert.deepEqual(page.reloads, [{url: 'https://example.test' + url, state: null}]);
    assert.equal(page.messages.at(-1), '삭제가 완료되었습니다');

    const reopened = createPage(page.location.href, page.history.state);
    assert.equal(reopened.visible('boardModal'), false);
    assert.deepEqual(reopened.requested, []);
});

test('a late follower response cannot reopen a closed modal or replace the next profile', async () => {
    const page = createPage('/member/detail');
    const {window, location} = page;
    const pending = Promise.withResolvers();
    const requests = [];
    window.fetch = (url, {signal}) => {
        requests.push({url, signal});
        if (requests.length === 1) return pending.promise;
        return {ok: true, json: async () => ({result: 10, follower: [], nextCursor: 0})};
    };
    window.initFollowerModal();
    const first = window.openFollowerModal('a+b@example.test');
    assert.match(requests[0].url, /email=a%2Bb%40example.test&cursor=0&limit=10/);
    window.closeFollowerModal();
    assert.equal(location.pathname, '/member/detail');
    assert.equal(requests[0].signal.aborted, true);
    await window.openFollowerModal('second@example.test');
    pending.resolve({ok: true, json: async () => ({result: -1})});
    await first;
    assert.equal(location.search, '?email=second%40example.test');
    const body = window.document.getElementById('followerModalBody');
    assert.equal(body.children[0].textContent, '팔로워가 없습니다');
    window.closeFollowerModal();
    assert.equal(page.visible('followerModal'), false);
    assert.equal(location.pathname, '/member/detail');
});

test('the reaction count opens both members with their emoji and follow state', async () => {
    const page = createPage('/board/main');
    const {window} = page;
    const viewer = {email: 'me@example.test', name: '나', profile: '/me'};
    const author = {email: 'author@example.test', name: '작성자', profile: '/author'};
    window.fetch = async url => {
        assert.equal(url, '/api/favorite/list?id=8&cursor=0&limit=10');
        return {ok: true, json: async () => ({
            email: viewer.email, result: 10, totalCount: 2, nextCursor: 0,
            list: [{id: 12, member: viewer, emoji: '👍'}, {id: 7, member: author, emoji: '❤️'}],
            following: {12: false, 7: true}
        })};
    };
    window.fnHref(8);
    await new Promise(setImmediate);
    assert.equal(page.visible('favoriteModal'), true);
    const rows = window.document.getElementById('favoriteModalBody').children[0].children;
    assert.equal(rows.length, 2);
    assert.match(rows[0].innerHTML, /👍 나/);
    assert.doesNotMatch(rows[0].innerHTML, /data-action="follow"/);
    assert.match(rows[1].innerHTML, /❤️ 작성자/);
    assert.match(rows[1].innerHTML, /data-following="true"/);
});

test('restores likes on a fresh load of the home page and closes with Back', async () => {
    const page = createPage('/board/main?tab=all#recent');
    const original = page.location.href;
    await page.window.openFavoriteModal(8);
    assert.equal(page.location.href, original);
    assert.equal(page.visible('favoriteModal'), true);

    const restored = createPage(page.location.href, page.history.state);
    assert.equal(restored.visible('favoriteModal'), true);
    assert.deepEqual(restored.requested, ['/api/favorite/list']);
    restored.restore(null);
    assert.equal(restored.visible('favoriteModal'), false);
    assert.equal(restored.replacements(), 0);

    page.window.closeFavoriteModal();
    assert.equal(page.history.state, null);
    assert.equal(page.location.href, original);
});

for (const overlay of ['Favorite', 'Comment']) {
    test(`restores the profile, post and ${overlay.toLowerCase()} overlay, then closes them in order`, async () => {
        const url = '/member/detail?email=author%40example.test';
        const page = createPage(url);
        await page.window.openBoardModal(7);
        await page.window.openBoardModal(8, false);
        const boardState = page.history.state;
        assert.equal(boardState.boardId, 8);
        await page.window[`open${overlay}Modal`](8);
        assert.equal(page.location.pathname + page.location.search, url);

        const restored = createPage(page.location.href, page.history.state);
        const modalId = `${overlay.toLowerCase()}Modal`;
        assert.equal(restored.visible('boardModal'), true);
        assert.equal(restored.visible(modalId), true);
        assert.equal(restored.requested[0], '/api/board/detail');
        if (overlay === 'Comment') assert.deepEqual(restored.comment(), {boardId: 8, returnUrl: url});

        restored.restore(boardState);
        assert.equal(restored.visible('boardModal'), true);
        assert.equal(restored.visible(modalId), false);
        restored.restore(null);
        await new Promise(resolve => setImmediate(resolve));
        assert.equal(restored.visible('boardModal'), false);
        assert.equal(restored.replacements(), 0);

        page.window[`close${overlay}Modal`]();
        assert.equal(page.history.state, boardState);
        page.window.closeBoardModal();
        assert.equal(page.history.state, null);
    });
}
