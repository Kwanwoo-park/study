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

function adminDashboard(responses) {
    const calls = [];
    const listeners = {};
    const elements = {};
    const get = id => elements[id] ??= new TemplateElement('div');
    const scope = {
        window: {addEventListener: (name, fn) => { listeners[name] = fn; }},
        document: {getElementById: get, createElement: tag => new TemplateElement(tag)},
        fetch: async url => {
            calls.push(url);
            const data = responses.shift();
            if (data instanceof Error) throw data;
            return {ok: true, json: async () => ({result: 10, pendingReports: 0, unacknowledged: 0,
                loginLocks: 0, failedJobs: 0, incidents: [], reports: [], ...data})};
        }
    };
    load(scope, 'core/client');
    load(scope, 'core/ui');
    load(scope, 'common/read');
    load(scope, 'report/format');
    load(scope, 'admin/main');
    const refresh = async () => {
        get('dashboard-refresh').dispatchEvent(new Event('click'));
        await new Promise(setImmediate);
    };
    return {get, calls, refresh, start: listeners.DOMContentLoaded, actions: get('dashboard-actions')};
}

test('the dashboard reads one summary and links directly to pending work without exposing private data', async () => {
    const page = adminDashboard([{
        pendingReports: 15, unacknowledged: 4, loginLocks: 1, failedJobs: 2,
        reports: [{id: 7, targetType: 'BOARD', reason: 'SPAM', registerTime: '2026-12-30T09:30:27',
            reporterName: 'private', description: 'private'}],
        incidents: [{id: 8, httpStatus: 503, requestMethod: 'GET', requestPath: '/board/all',
            occurrenceCount: 3, occurredAt: '2026-12-30T10:00:00', requestIp: 'private'}]
    }]);
    await page.start();
    assert.deepEqual(page.calls, ['/api/admin/dashboard']);
    assert.deepEqual(page.actions.querySelectorAll('a').map(a => a.href), [
        '/admin/system/incidents?status=pending', '/admin/report', '/admin/login-security', '/admin/operations#jobs/failed'
    ]);
    assert.match(page.actions.textContent, /접수 대기 신고15건/);
    const reports = page.get('recent-report-list');
    const incidents = page.get('recent-incident-list');
    assert.equal(reports.querySelector('a').href, '/admin/report#report-7');
    assert.match(reports.textContent, /게시글.*스팸.*09:30/);
    assert.equal(incidents.querySelector('a').href, '/admin/system/incidents?id=8');
    assert.match(incidents.textContent, /HTTP 503.*GET \/board\/all.*3회 발생/);
    assert.doesNotMatch(reports.textContent + incidents.textContent, /private/);
});

test('a healthy dashboard requires known zero counts and a failed refresh can be retried', async () => {
    const page = adminDashboard([{}, {loginLocks: null}, new Error('unavailable'), {}]);
    await page.start();
    assert.match(page.actions.textContent, /조치가 필요한 항목이 없습니다/);
    assert.equal(page.get('dashboard-lists').hidden, true);
    await page.refresh();
    assert.equal(page.actions.querySelector('a').href, '/admin/login-security');
    assert.match(page.actions.textContent, /확인 불가/);
    assert.equal(page.actions.querySelector('.dashboard-ok'), null);
    await page.refresh();
    assert.equal(page.actions.textContent, '');
    assert.equal(page.get('dashboard-refresh').textContent, '다시 시도');
    await page.refresh();
    assert.equal(page.get('dashboard-refresh').textContent, '새로고침');
    assert.match(page.actions.textContent, /조치가 필요한 항목이 없습니다/);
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
