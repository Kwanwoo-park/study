const test = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const vm = require('node:vm');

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
    load(scope, 'board/common-actions');
    await Promise.all([scope.fnLike(18), scope.fnLike('18')]);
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
    let scroll;
    const container = {
        scrollTop: 1, clientHeight: 1, scrollHeight: 2,
        addEventListener: (name, fn) => { scroll = fn; },
        removeEventListener: () => { scroll = null; },
    };
    const scope = {
        URLSearchParams, alert() {}, console: {error() {}},
        readJson: async url => {
            const params = new URL(url, 'https://example.test').searchParams;
            calls.push([params.get('cursor'), params.get('before')]);
            if (calls.length === 2) throw Error('temporary');
            const first = calls.length === 1;
            return {result: 10, boards: [first ? 9 : 8], nextCursor: first ? 2 : 0, nextBefore: '2026-12-17T00:00|9'};
        }
    };
    load(scope, 'board/pager');
    await scope.bindBoardPager(container, {path: '/feed', params: {limit: 1}, render: page => rendered.push(...page.boards)});
    scroll();
    scroll();
    await new Promise(setImmediate);
    scroll();
    await new Promise(setImmediate);
    assert.deepEqual(calls, [['0', null], ['1', '2026-12-17T00:00|9'], ['1', '2026-12-17T00:00|9']]);
    assert.deepEqual(rendered, [9, 8]);
    assert.equal(scroll, null);
});
