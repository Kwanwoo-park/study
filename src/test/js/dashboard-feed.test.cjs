const test = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const vm = require('node:vm');
const {TemplateElement} = require('./template-fixture.cjs');

function load(scope, script) {
    vm.runInNewContext(readFileSync('src/main/resources/static/js/' + script + '.js', 'utf8'), scope);
}

test('two rapid likes share a request and render the authoritative count', async () => {
    const icon = {dataset: {reaction: ''}, setAttribute() {}};
    const count = {textContent: '2'};
    const calls = [];
    const scope = {
        document: {getElementById: id => id === 'like18' ? icon : count},
        Study: {notify: assert.fail, api: async (url, method) => {
            calls.push([url, method]);
            return {mine: '❤️', counts: {'❤️': 11, '👏': 3}};
        }}
    };
    const {toggleReaction} = require('../../main/resources/static/js/board/common-actions.mjs');
    await Promise.all([toggleReaction(18, false, scope), toggleReaction('18', false, scope)]);
    assert.deepEqual(calls, [['/reactions/board/18?emoji=' + encodeURIComponent('❤️'), 'PUT']]);
    assert.equal(count.textContent, '14');
    assert.equal(icon.dataset.reaction, '❤️');
});

test('an unavailable activity card does not prevent other cards or reports loading', async () => {
    const calls = [];
    let start;
    const scope = {
        window: {addEventListener: (name, fn) => { start = fn; }},
        document: {getElementById: () => ({})},
        fetch: async url => {
            calls.push(url);
            if (url.endsWith('/online')) throw Error('unavailable');
            return {ok: true, json: async () => ({result: 1, count: 0, list: []})};
        }
    };
    load(scope, 'core/client');
    load(scope, 'common/read');
    load(scope, 'report/format');
    load(scope, 'admin/main');
    const states = [];
    scope.renderActivityCard = (el, data) => states.push(data.count);
    await start();
    assert.deepEqual(states, ['—', 0, 0, 0]);
    assert.equal(calls.includes('/api/admin/report'), true);
    assert.equal(calls.includes('/api/admin/chat/active'), true);
});

test('gallery paging preserves both cursors through a failure and ignores concurrent scrolls', async () => {
    const calls = [];
    const rendered = [];
    const list = new TemplateElement('section');
    let scroll;
    const container = {
        scrollTop: 1, clientHeight: 1, scrollHeight: 2,
        addEventListener: (name, fn) => { scroll = fn; },
        removeEventListener: () => { scroll = null; },
    };
    const scope = {
        document: {createElement: tag => new TemplateElement(tag)}, console: {error() {}},
        async fetch(url) {
            const params = new URL(url, 'https://example.test').searchParams;
            calls.push([params.get('cursor'), params.get('before')]);
            if (calls.length === 1 || calls.length === 3) throw Error('temporary');
            const first = calls.length === 2;
            return {ok: true, json: async () => ({result: 10, boards: [first ? 9 : 8],
                nextCursor: first ? 2 : 0, nextBefore: '2026-12-17T00:00|9'})};
        }
    };
    load(scope, 'core/client');
    load(scope, 'core/ui');
    const {bindBoardPager} = require('../../main/resources/static/js/board/pager.mjs');
    await bindBoardPager(container, {list, path: '/feed', params: {limit: 1}, render: page => rendered.push(...page.boards)}, scope);
    assert.equal(list.textContent, '게시글 다시 불러오기');
    list.querySelector('button').dispatchEvent(new Event('click'));
    await new Promise(setImmediate);
    assert.equal(list.textContent, '게시글 더 보기');
    scroll();
    scroll();
    await new Promise(setImmediate);
    scroll();
    await new Promise(setImmediate);
    assert.equal(list.children.length, 0);
    assert.deepEqual(calls, [['0', null], ['0', null], ['1', '2026-12-17T00:00|9'], ['1', '2026-12-17T00:00|9']]);
    assert.deepEqual(rendered, [9, 8]);
    assert.equal(scroll, null);
});
