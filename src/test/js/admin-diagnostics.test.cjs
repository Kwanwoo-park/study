const {test} = require('node:test');
const assert = require('node:assert/strict');
const {Element, run, tick} = require('./admin-fixture.cjs');

function render(page, api, clipboard) {
    const context = {
        URLSearchParams, location: {search:''}, navigator: {clipboard}, confirm: () => true,
        document: {createElement: () => new Element()}
    };
    context.window = context;
    run(context, 'studio/kit');
    Object.assign(context.Study, {api, notify() {}});
    run(context, 'admin/diagnostics');
    return context.adminDiagnostics[page]();
}

function find(root, label) {
    if (!(root instanceof Element)) return;
    if (root.getAttribute('aria-label') === label || (root.onclick && root.textContent === label)) return root;
    for (const child of root.children) {
        const hit = find(child, label);
        if (hit) return hit;
    }
}
const click = (root, label) => find(root, label).onclick({preventDefault() {}});

test('job filters use the latest snapshot and running tasks stay disabled across redraws', async () => {
    let stale, finish, calls = 0;
    const root = render('jobs', (path, method) => {
        if (++calls === 1) return new Promise(resolve => stale = resolve);
        if (method === 'POST') return new Promise(resolve => finish = resolve);
        return [
            {name:'Ledger.check', failures:[], running:true, manual:true},
            {name:'Redis.sample', failures:[], manual:true, last:{total:3, failed:1, succeeded:2, millis:9}},
            {name:'Job.record', failures:[], last:{error:'TestError', millis:1}}
        ];
    });
    await click(root, '새로고침');
    stale([]);
    await tick();
    assert.match(root.textContent, /실행 중1개실패1개부분 실패1개/);
    assert.equal(find(root, 'Ledger.check 수동 실행').disabled, true);
    const status = find(root, '작업 상태');
    status.value = '부분 실패';
    status.onchange();
    assert.match(root.textContent, /전체 3개 중 1개 표시/);
    const search = find(root, '작업 이름 검색');
    search.value = 'other';
    search.oninput();
    assert.match(root.textContent, /조건에 맞는 작업이 없습니다/);
    await click(root, '필터 초기화');
    const pending = click(root, 'Redis.sample 수동 실행');
    search.value = 'redis';
    search.oninput();
    assert.equal(find(root, 'Redis.sample 수동 실행').disabled, true);
    finish();
    await pending;
    assert.equal(calls, 4);
    assert.equal(find(root, 'Redis.sample 수동 실행').disabled, false);
});

test('trace details span overlapping steps, distinguish retries and copy the loaded ID', async () => {
    const traceId = '87b25d7c-3429-46d1-aad2-893fd6cfc932';
    const steps = ['FAILED','RETRY','DEAD_LETTER','OK'].map((result, i) =>
        ({traceId, stage:'KAFKA_SEND', startedAt:1000+i*10, result, elapsedMs:i === 0 ? 60 : 5}));
    let copied, calls = 0;
    const root = render('traces', path => {
        calls++;
        return {steps:path.endsWith('?id='+traceId) ? steps : [steps[0]], dropped:0, storageErrors:0};
    }, {writeText(value) { copied = value; }});
    await tick();
    await click(root, '요청 '+traceId+' 조회');
    assert.match(root.textContent, /조회 단계4건기록 구간60ms실패·최종 실패2건재시도1건/);
    find(root, '요청 ID (X-Study-Request)').value = 'invalid';
    await click(root, 'ID 복사');
    assert.equal(copied, traceId);
    await click(root, '조회');
    assert.match(root.textContent, /요청 ID 형식/);
    assert.equal(calls, 2);
    await click(root, '최근 50단계');
    assert.ok(find(root, '요청 '+traceId+' 조회'));
});
