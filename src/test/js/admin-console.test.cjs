const {test} = require('node:test');
const assert = require('node:assert/strict');
const {Element, run, tick} = require('./admin-fixture.cjs');

function admin(search, respond, hash = '') {
    const root = new Element();
    const links = ['overview', 'review', 'performance', 'resources', 'jobs', 'traces', 'usage', 'audits'].map(key =>
        Object.assign(new Element(), {hash: '#' + key}));
    const calls = [];
    const location = {search, hash};
    const context = {
        location, URLSearchParams,
        document: {
            getElementById: id => id === 'admin-operations' && root,
            querySelectorAll: () => links,
            createElement: () => new Element()
        },
        async fetch(path, options) {
            calls.push(path);
            assert.equal(options.method, 'GET');
            return Response.json(await respond(path));
        }
    };
    context.window = context;
    context.addEventListener = (name, callback) => context[name] = callback;
    run(context, 'studio/kit', 'admin/diagnostics', 'admin/work-review', 'admin/audit-history', 'admin/ops-statistics', 'admin/operations');
    const nodes = node => [node, ...node.children.filter(child => child instanceof Element).flatMap(nodes)];
    return {
        root, calls,
        find: test => nodes(root).find(test),
        field: label => nodes(root).find(n => n.attributes['aria-label'] === label),
        active: () => links.filter(link => link.attributes['aria-current']).map(link => link.hash),
        select(hash) { location.hash = hash; return context.hashchange(); }
    };
}

test('a bug-report link requests just the matching trace and keeps the other tools idle', async () => {
    const trace = '1e702f9e-3687-448b-8307-0938e61bc924';
    const console = admin('?trace=' + trace, () => ({steps: [], dropped: 0, storageErrors: 0}));
    await tick();
    assert.deepEqual(console.active(), ['#traces']);
    assert.deepEqual(console.calls, ['/api/studio/admin/traces?id=' + trace]);
    assert.match(console.root.textContent, /기록이 없습니다/);
});

test('switching admin tabs ignores a late response and does not launch unrelated diagnostics', async () => {
    let complete;
    const delayed = new Promise(resolve => complete = resolve);
    const console = admin('', path => path.endsWith('/ops/overview') ? delayed : []);
    await console.select('#jobs');
    await tick();
    assert.match(console.root.textContent, /등록된 예약 작업이 없습니다/);
    complete({
        sample: {alerts: []}, flags: {}, maintenance: {}
    });
    await tick();
    assert.deepEqual(console.active(), ['#jobs']);
    assert.match(console.root.textContent, /스케줄러/);
    assert.deepEqual(console.calls, ['/api/studio/admin/ops/overview', '/api/studio/admin/jobs']);
});

test('the overview distinguishes a pending or delayed check from a healthy sample', async () => {
    const data = {at:'2026-12-28T13:00:00', sample:{alerts:[]}, unacknowledged:4, failedJobs:1,
        recentFailures:2, flags:{club:false, cinema:true}, maintenance:{}};
    const page = admin('', () => data);
    await tick();
    assert.match(page.root.textContent, /첫 점검 대기/);
    assert.match(page.root.textContent, /미확인 장애4건/);
    assert.equal(page.field('상영회 중지').disabled, true);
    data.sample = {checkedAt:'2026-12-28T12:58:59', alerts:['Kafka 연결 실패']};
    await page.select('#overview');
    assert.match(page.root.textContent, /점검 지연/);
    assert.ok(page.find(n => n.attributes.href === '/admin/kafka' && n.textContent.includes('Kafka 연결 실패')));
    assert.deepEqual(page.calls, Array(2).fill('/api/studio/admin/ops/overview'));
});

test('the failed job shortcut opens the matching list and preserves the pending schedule in this page', async () => {
    const data = {sample:{alerts:[]}, flags:{}, failedJobs:1, maintenance:{}};
    const page = admin('', path => path.endsWith('/jobs') ? [
        {name:'Success.run', failures:[], last:{millis:2}},
        {name:'Alert.run', failures:[], last:{error:'failure', millis:3}}
    ] : data);
    await tick();
    const field = '회원에게 표시할 점검 안내';
    const note = page.field(field);
    note.value = '내일 점검 예정';
    note.oninput();
    const link = page.find(n => n.attributes.href && n.textContent.includes('직전 실행 실패'));
    await page.select(link.attributes.href);
    await tick();
    assert.deepEqual(page.active(), ['#jobs']);
    assert.equal(page.field('작업 상태').value, 'failed');
    assert.match(page.root.textContent, /Alert.run/);
    assert.doesNotMatch(page.root.textContent, /Success.run/);
    assert.ok(page.find(n => n.attributes['data-label'] === '상태' && n.textContent === '실패'));
    await page.select('#overview');
    assert.equal(page.field(field).value, '내일 점검 예정');
    const click = text => page.find(n => n.onclick && n.textContent === text).onclick({preventDefault() {}});
    await click('새로고침');
    assert.equal(page.field(field).value, '내일 점검 예정');
    await click('점검 예약');
    assert.equal(page.field('점검 시작').focused, true);
    assert.equal(page.field('점검 시작').attributes['aria-invalid'], 'true');
    await click('수정 취소');
    assert.equal(page.field(field).value, '');
    assert.equal(page.field('점검 시작').attributes['aria-invalid'], undefined);
});

test('audit searches discard stale responses and keep the same filters across a cursor', async () => {
    let complete;
    const delayed = new Promise(resolve => complete = resolve);
    const item = {at:'2026-12-28T09:00:00', label:'PUT /api/studio/admin/flags/{name}', actor:9, status:403};
    const page = admin('', path => {
        if (!path.includes('actor=')) return delayed;
        if (path.includes('cursor=')) return {items:[{...item, status:500}]};
        return {items:[item], nextCursor:'2026-12-28T09:00|7'};
    }, '#audits');
    await tick();
    page.field('처리 결과').value = 'failed';
    page.field('관리자 ID').value = '9';
    page.field('요청 경로 검색').value = '/flags';
    const form = page.find(n => n.attributes.role === 'search');
    await form.trigger('submit', {preventDefault() {}});
    complete({items:[]});
    await tick();
    assert.match(page.root.textContent, /관리자 #9.*HTTP 403/);
    await page.find(n => n.textContent === '다음 페이지' && n.onclick).onclick({preventDefault() {}});
    assert.match(page.root.textContent, /2페이지.*HTTP 500/);
    assert.deepEqual(page.calls, ['/api/studio/admin/audits?days=7&result=all',
        '/api/studio/admin/audits?days=7&result=failed&actor=9&path=%2Fflags',
        '/api/studio/admin/audits?days=7&result=failed&actor=9&path=%2Fflags&cursor=2026-12-28T09%3A00%7C7']);
});

test('API failure filters and latency sorting use the loaded routes only', async () => {
    const route = {calls:5, failed:0, limited:1, averageMs:9, p95:12, p99:30};
    const page = admin('', path => path.endsWith('/usage') ? {
        audience:{usage:{}, dau:1, wau:1, mau:1, returning:0},
        chatClients:{calls:[],issues:[],clients:[],files:{files:3,retained_bytes:1048576}}
    } : {
        at:'2026-12-28T12:00:00', sizes:[], builds:[], slow:[], search:[],
        routes:[{...route,route:'GET /fast'}, {...route,route:'POST /slow', p95:100, failed:1}]
    }, '#performance');
    await tick();
    const sort = page.field('정렬 기준');
    sort.value = 'p95';
    sort.onchange();
    assert.match(page.root.textContent, /POST \/slow.*GET \/fast/);
    const filter = page.field('응답 구분');
    filter.value = 'failed';
    filter.onchange();
    assert.match(page.root.textContent, /2개 경로 중 1개 표시/);
    assert.doesNotMatch(page.root.textContent, /GET \/fast/);
    await page.select('#usage');
    assert.match(page.root.textContent, /첨부파일 3개 · 1.0 MB/);
    assert.deepEqual(page.calls, ['/api/studio/admin/ops/performance', '/api/studio/admin/ops/usage']);
});

test('the bottom shortcut toggles the directory without leaving the selected console tab', () => {
    const link = new Element();
    let click, toggle, focus = 0;
    link.addEventListener = (_, listener) => click = listener;
    const directory = {
        id: 'admin-tools', open: false,
        addEventListener: (_, listener) => toggle = listener,
        querySelector: () => ({focus() { focus++; }}),
        scrollIntoView() {}
    };
    run({
        document: {getElementById: () => directory, querySelector: () => link}
    }, 'admin/console');
    let prevented = 0;
    const event = {button: 0, preventDefault() { prevented++; }};
    click(event);
    toggle();
    assert.equal(link.attributes['aria-expanded'], 'true');
    assert.equal(focus, 1);
    click(event);
    toggle();
    assert.equal(link.attributes['aria-expanded'], 'false');
    assert.equal(prevented, 2);
});
