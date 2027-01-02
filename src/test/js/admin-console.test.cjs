const {test} = require('node:test');
const assert = require('node:assert/strict');
const {Element, setupOperations, tick} = require('./admin-fixture.cjs');
const {mountOperations} = require('../../main/resources/static/js/admin/operations.mjs');

function admin(search, respond, hash = '') {
    const root = new Element();
    const links = ['overview', 'review', 'performance', 'resources', 'jobs', 'traces', 'usage', 'audits'].map(key =>
        Object.assign(new Element(), {hash: '#' + key}));
    const calls = [];
    const location = {search, hash};
    const context = {
        location, URLSearchParams, FormData, confirm: () => true,
        document: {
            getElementById: id => id === 'admin-operations' && root,
            querySelectorAll: () => links,
            createElement: tag => Object.assign(new Element(), {tag, scrollIntoView() {}})
        },
        async fetch(path, options) {
            calls.push(path);
            assert.equal(options.method, path.endsWith('/maintenance') ? 'PUT' : 'GET');
            if (path.endsWith('/token')) return Response.json({token: 'test'});
            return Response.json(await respond(path));
        }
    };
    context.addEventListener = (name, callback) => context[name] = callback;
    setupOperations(context);
    const nodes = node => [node, ...node.children.filter(child => child instanceof Element).flatMap(nodes)];
    root.querySelector = tag => nodes(root).find(node => node.tag === tag);
    mountOperations(context);
    return {
        root, calls,
        find: test => nodes(root).find(test),
        field: label => nodes(root).find(n => n.attributes['aria-label'] === label),
        active: () => links.filter(link => link.attributes['aria-current']).map(link => link.hash),
        select(hash) { location.hash = hash; return context.hashchange({type:'hashchange'}); }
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
    assert.equal(console.root.getAttribute('aria-busy'), 'true');
    await console.select('#jobs');
    assert.ok(console.root.querySelector('h2').focused);
    assert.equal(console.root.getAttribute('aria-busy'), undefined);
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

test('an unknown tab uses the overview and its retry clears the failed state', async () => {
    let attempts = 0;
    const page = admin('', () => {
        if (++attempts === 1) throw new Error('연결 실패');
        return {sample:{alerts:[]}, flags:{}, maintenance:{}};
    }, '#not-a-page');
    await tick();
    assert.deepEqual(page.active(), ['#overview']);
    assert.equal(page.find(node => node.attributes.role === 'alert').textContent, '연결 실패');
    assert.equal(page.root.getAttribute('aria-busy'), undefined);
    await page.find(node => node.onclick && node.textContent === '다시 시도').onclick({preventDefault() {}});
    assert.match(page.root.textContent, /첫 점검 대기/);
    assert.equal(attempts, 2);
});

test('the overview distinguishes a pending or delayed check from a healthy sample', async () => {
    const data = {at:'2026-12-28T13:00:00', sample:{alerts:[]}, unacknowledged:4, failedJobs:1,
        recentFailures:2, flags:{club:false, cinema:true}, maintenance:{}};
    const page = admin('', () => data);
    await tick();
    assert.match(page.root.textContent, /첫 점검 대기/);
    assert.match(page.root.textContent, /미확인 장애4건/);
    assert.equal(page.find(n => ['#review', '#audits', '/admin/redis', '/admin/kafka'].includes(n.attributes.href)), undefined);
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

function reserve(page) {
    for (const [label, value] of [['회원에게 표시할 점검 안내', '첫 점검'], ['점검 시작', '2099-01-01T09:00'], ['점검 종료', '2099-01-01T11:00']]) {
        const input = page.field(label);
        input.value = value;
        input.oninput();
    }
    return page.find(n => n.onclick && n.textContent === '점검 예약').onclick({preventDefault() {}});
}

test('a late overview cannot consume the schedule confirmation before the next visit', async () => {
    const pending = Promise.withResolvers();
    const overview = {sample:{alerts:[]}, flags:{}, maintenance:{}};
    let reads = 0;
    const page = admin('', path => {
        if (path.endsWith('/jobs')) return [];
        if (path.endsWith('/maintenance')) return {};
        return ++reads === 2 ? pending.promise : overview;
    });
    await tick();
    const saving = reserve(page);
    await tick();
    assert.equal(reads, 2);
    await page.select('#jobs');
    pending.resolve(overview);
    await saving;
    await page.select('#overview');
    assert.match(page.root.textContent, /점검 일정을 저장했습니다/);
    await page.select('#overview');
    assert.doesNotMatch(page.root.textContent, /점검 일정을 저장했습니다/);
});

test('a late maintenance save preserves edits from a newer overview', async () => {
    const pending = Promise.withResolvers();
    const page = admin('', path => {
        if (path.endsWith('/jobs')) return [];
        if (path.endsWith('/maintenance')) return pending.promise;
        return {sample:{alerts:[]}, flags:{}, maintenance:{}};
    });
    await tick();
    const saving = reserve(page);
    await tick();
    assert.equal(page.calls.at(-1), '/api/studio/admin/maintenance');
    await page.select('#jobs');
    await page.select('#overview');
    const message = page.field('회원에게 표시할 점검 안내');
    message.value = '새 일정 초안';
    message.oninput();
    pending.resolve({});
    await saving;
    await page.select('#overview');
    assert.equal(page.field('회원에게 표시할 점검 안내').value, '새 일정 초안');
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

test('active member counts separate periods, formatted values and the daily feature breakdown', async () => {
    const page = admin('', () => ({
        audience:{dau:0, wau:1234, mau:12345, returning:0, usage:{}},
        chatClients:{calls:[], issues:[], clients:[], files:{files:0, retained_bytes:0}}
    }), '#usage');
    await tick();
    const metrics = page.root.querySelector('dl');
    assert.deepEqual(metrics.children.map(item => item.children.map(node => node.textContent)), [
        ['오늘', '0\u00a0명'], ['최근 7일', '1,234\u00a0명'],
        ['최근 30일', '12,345\u00a0명'], ['재방문율', '0\u00a0%']
    ]);
    assert.match(page.root.textContent, /어제 활동한 회원 중 오늘 다시 방문한 비율.*오늘의 기능별 이용률.*아직 집계된 이용 기록이 없습니다/);
});

test('usage compares Korean calendar days and distinguishes missing online samples from zero', async () => {
    const day = {signups: 12, posts: 34, comments: 56, activeRooms: 78, messages: 1234};
    const trends = {
        daily: [{...day, date:'2026-12-30', signupChangePercent:null},
            {...day, date:'2026-12-31', signupChangePercent:-5.5},
            {...day, date:'2027-01-01', signupChangePercent:10}],
        hourly: [{hour:'2026-12-31T22:00', peakOnline:null}, {hour:'2026-12-31T23:00', peakOnline:0},
            {hour:'2027-01-01T00:00', peakOnline:1234}]
    };
    const page = admin('', () => ({
        audience:{dau:0, wau:0, mau:0, returning:0, usage:{}}, trends,
        chatClients:{calls:[], issues:[], clients:[], files:{files:0, retained_bytes:0}}
    }), '#usage');
    await tick();
    const daily = page.field('일별 가입 및 활동 내역').children[0];
    const rows = daily.children.find(node => node.tag === 'tbody').children;
    assert.deepEqual(rows[0].children.map(cell => cell.textContent), ['01/01오늘', '12', '+10%', '34', '56', '78', '1,234']);
    assert.equal(rows[1].children[2].textContent, '-5.5%');
    assert.equal(rows[2].children[2].textContent, '—');
    assert.match(page.root.textContent, /최대 1,234명 · 01\/01 00:00/);
    assert.ok(page.find(n => n.attributes.title === '12/31 23:00 · 0명'));
    assert.ok(page.find(n => n.attributes.title === '12/31 22:00 · 미측정'));
    const refresh = page.find(n => n.onclick && n.textContent === '새로고침');
    trends.hourly = trends.hourly.slice(0, 2);
    await refresh.onclick({preventDefault() {}});
    assert.match(page.root.textContent, /최대 0명/);
    assert.doesNotMatch(page.root.textContent, /NaN|Infinity/);
    trends.hourly = trends.hourly.slice(0, 1);
    await refresh.onclick({preventDefault() {}});
    assert.match(page.root.textContent, /아직 측정 기록이 없습니다/);
    assert.doesNotMatch(page.root.textContent, /최대 0명/);
    assert.deepEqual(page.calls, Array(3).fill('/api/studio/admin/ops/usage'));
});
