const {test} = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const {join} = require('node:path');
const vm = require('node:vm');
const {installTemplates, TemplateElement} = require('./template-fixture.cjs');

const {initMemberBoardModal} = require('../../main/resources/static/js/member/board-modal.mjs');
const {bindDiscussion, memberModal} = require('../../main/resources/static/js/board/discussion.mjs');
const scripts = ['core/client', 'core/ui'].map(name =>
    readFileSync(join(__dirname, `../../main/resources/static/js/${name}.js`), 'utf8'));

function response(data, ok = true) {
    return {ok, json: async () => data};
}

function createPage(url, state = null, deletions = []) {
    const location = new URL(url, 'https://example.test');
    const entries = [{url: location.href, state}];
    const listeners = [];
    const elements = new Map();
    const requested = [];
    const reloads = [];
    let replacements = 0;

    const restore = state => listeners.forEach(listener => listener({state}));
    const history = {
        get state() { return entries.at(-1).state; },
        pushState(newState, _, newUrl = location.href) {
            location.href = new URL(newUrl, location).href;
            entries.push({url: location.href, state: newState});
        },
        replaceState(newState, _, newUrl = location.href) {
            location.href = new URL(newUrl, location).href;
            entries[entries.length - 1] = {url: location.href, state: newState};
            replacements++;
        },
        back() {
            entries.pop();
            location.href = entries.at(-1).url;
            restore(history.state);
        },
    };
    location.reload = () => reloads.push({url: location.href, state: history.state});
    const document = {
        addEventListener() {},
        body: new TemplateElement('body'),
        createElement: tag => new TemplateElement(tag),
        getElementById(id) {
            const inside = elements.get('boardModalBody')?.querySelector('#' + id);
            if (inside) return inside;
            if (!elements.has(id)) {
                const element = new TemplateElement('div');
                element.classList.add('hidden');
                elements.set(id, element);
            }
            return elements.get(id);
        },
    };
    installTemplates(document);
    const window = vm.createContext({
        AbortController, history, document, location,
        addEventListener(name, listener) { if (name === 'popstate') listeners.push(listener); },
        preloadAdjacentImages() {}, requestAnimationFrame() {},
        fetch: async (path, options) => {
            const request = new URL(path, location);
            requested.push(request.pathname);
            if (request.pathname === '/api/board/view/delete') {
                assert.equal(options.method, 'DELETE');
                return deletions.shift();
            }
            if (request.pathname === '/api/comment/list') {
                assert.equal(request.searchParams.get('id'), '8');
                return response({result: 10, list: [{id: 17, member: {email: 'writer@example.test'}, comments: '답변'}],
                    nextCursor: 0, totalCount: 1});
            }
            if (request.pathname === '/api/favorite/list') return response({result: 10, list: [], nextCursor: 0});
            const board = {id: Number(request.searchParams.get('id')), img: [], registerTime: '2026-12-06',
                member: {email: 'author@example.test', name: 'Author'}, content: 'Post'};
            return response({result: 10, board, email: board.member.email});
        },
        alert: deletions.length ? () => {} : assert.fail,
    });
    window.window = window;
    scripts.forEach(script => vm.runInContext(script, window));
    const modal = location.pathname.startsWith('/member/') ? initMemberBoardModal(window) : {};
    const discussion = bindDiscussion(window);
    return {...modal, ...discussion, window, history, location, requested, reloads, restore, replacements: () => replacements,
        visible: id => !document.getElementById(id).classList.contains('hidden')};
}

test('deleting from a profile modal clears its history state before refreshing the profile', async () => {
    const url = '/member/search/detail?email=author%40example.test#posts';
    const page = createPage(url, null, [
        response({result: -404}, false),
        response({result: 1, email: 'author@example.test'})
    ]);
    await page.openBoardModal(8);

    const remove = page.window.document.getElementById('modalDelete');
    page.window.confirm = () => false;
    await remove.onclick();
    assert.equal(page.requested.includes('/api/board/view/delete'), false);
    page.window.confirm = () => true;
    await remove.onclick();
    assert.equal(page.visible('boardModal'), true);
    assert.equal(page.history.state.boardId, 8);
    assert.deepEqual(page.reloads, []);

    await remove.onclick();
    assert.equal(page.visible('boardModal'), false);
    assert.equal(page.history.state, null);
    assert.deepEqual(page.reloads, [{url: 'https://example.test' + url, state: null}]);

    const reopened = createPage(page.location.href, page.history.state);
    assert.equal(reopened.visible('boardModal'), false);
    assert.deepEqual(reopened.requested, []);
});

test('a late follower response cannot reopen a closed modal or replace the next profile', async () => {
    const {window, location, visible} = createPage('/member/detail');
    const pending = Promise.withResolvers();
    const requests = [];
    window.fetch = (url, {signal}) => {
        requests.push({url, signal});
        if (requests.length === 1) return pending.promise;
        return response({result: 10, follower: [], nextCursor: 0});
    };
    const follower = memberModal('follower', window);
    const first = follower.open('a+b@example.test');
    assert.match(requests[0].url, /email=a%2Bb%40example.test&cursor=0&limit=10/);
    follower.close();
    assert.equal(location.pathname, '/member/detail');
    assert.equal(requests[0].signal.aborted, true);
    await follower.open('second@example.test');
    const body = window.document.getElementById('followerModalBody');
    const current = body.children[0];
    pending.resolve(response({result: -1}));
    await first;
    assert.equal(location.search, '?email=second%40example.test');
    assert.ok(current);
    assert.equal(body.children[0], current);
    follower.close();
    assert.equal(visible('followerModal'), false);
    assert.equal(location.pathname, '/member/detail');
});

test('the reaction count opens both members with their emoji and follow state', async () => {
    const {window, visible, favorite} = createPage('/board/main');
    const viewer = {email: 'me@example.test', name: '나', profile: '/me'};
    const author = {email: 'author@example.test', name: '작성자', profile: '/author'};
    window.fetch = async url => {
        assert.equal(url, '/api/favorite/list?id=8&cursor=0&limit=10');
        return response({
            email: viewer.email, result: 10, totalCount: 2, nextCursor: 0,
            list: [{id: 12, member: viewer, emoji: '👍'}, {id: 7, member: author, emoji: '❤️'}],
            following: {12: false, 7: true}
        });
    };
    favorite.open(8);
    await new Promise(setImmediate);
    assert.equal(visible('favoriteModal'), true);
    const rows = window.document.getElementById('favoriteModalBody').children[0].children;
    assert.equal(rows.length, 2);
    assert.equal(rows[0].querySelector('[data-member-name]').textContent, '👍 나');
    assert.equal(rows[0].querySelector('[data-member-index]'), null);
    assert.equal(rows[0].querySelector('[data-action]'), null);
    assert.equal(rows[1].querySelector('[data-member-name]').textContent, '❤️ 작성자');
    assert.equal(rows[1].querySelector('[data-action]').dataset.following, 'true');
});

test('restores likes on a fresh load of the home page and closes with Back', async () => {
    const page = createPage('/board/main?tab=all#recent');
    const original = page.location.href;
    await page.favorite.open(8);
    assert.equal(page.location.href, original);
    assert.equal(page.visible('favoriteModal'), true);

    const restored = createPage(page.location.href, page.history.state);
    assert.equal(restored.visible('favoriteModal'), true);
    assert.deepEqual(restored.requested, ['/api/favorite/list']);
    restored.restore(null);
    assert.equal(restored.visible('favoriteModal'), false);
    assert.equal(restored.replacements(), 0);

    page.favorite.close();
    assert.equal(page.history.state, null);
    assert.equal(page.location.href, original);
});

for (const overlay of ['Favorite', 'Comment']) {
    test(`restores the profile, post and ${overlay.toLowerCase()} overlay, then closes them in order`, async () => {
        const url = '/member/detail?email=author%40example.test';
        const page = createPage(url);
        await page.openBoardModal(7);
        await page.openBoardModal(8, false);
        const boardState = page.history.state;
        assert.equal(boardState.boardId, 8);
        await page[overlay.toLowerCase()].open(8);
        assert.equal(page.location.pathname + page.location.search, url);

        const restored = createPage(page.location.href, page.history.state);
        const modalId = `${overlay.toLowerCase()}Modal`;
        assert.equal(restored.visible('boardModal'), true);
        assert.equal(restored.visible(modalId), true);
        assert.equal(restored.requested[0], '/api/board/detail');
        if (overlay === 'Comment') {
            await new Promise(setImmediate);
            const report = restored.window.document.getElementById('commentModalList').querySelector('.comment-modal-report-link');
            assert.equal(new URL(report.href, restored.location.href).searchParams.get('returnUrl'), url);
        }

        restored.restore(boardState);
        assert.equal(restored.visible('boardModal'), true);
        assert.equal(restored.visible(modalId), false);
        restored.restore(null);
        await new Promise(setImmediate);
        assert.equal(restored.visible('boardModal'), false);
        assert.equal(restored.replacements(), 0);

        page[overlay.toLowerCase()].close();
        assert.equal(page.history.state, boardState);
        page.closeBoardModal();
        assert.equal(page.history.state, null);
    });
}
