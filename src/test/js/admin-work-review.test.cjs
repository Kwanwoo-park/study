const {test} = require('node:test');
const assert = require('node:assert/strict');
const {Element, setupOperations, tick} = require('./admin-fixture.cjs');
const {createWorkReview} = require('../../main/resources/static/js/admin/work-review.mjs');

const data = {
    waiting: [
        {kind: 'CHAT', id: 'failed-task', due: '2026-12-28T10:00:00', failed: true, seconds: 3630},
        {kind: 'TODO', id: 'other-task', due: '2026-12-28T11:00:00', failed: false, seconds: 30}
    ],
    failures: [{method: 'GET', path: '/api/test', type: 'Failure', status: 503, count: 7}],
    checks: {정상: 0, 오류: 3}, usage: {}
};

function setup(fetch, confirm = () => true) {
    const context = {fetch, confirm, document: {createElement: () => new Element()}};
    setupOperations(context);
    const root = new Element();
    const render = createWorkReview(context);
    root.append(...render());
    const walk = node => node instanceof Element ? [node, ...node.children.flatMap(walk)] : [];
    return {root, find: test => walk(root).find(test)};
}

test('work review filters only the displayed queue and links to the right incident group', async () => {
    let requests = 0;
    const {root, find} = setup(async () => { requests++; return Response.json(data); });
    await tick();
    const state = find(node => node.attributes['aria-label'] === '작업 상태');
    state.value = 'failed';
    state.onchange();
    assert.doesNotMatch(root.textContent, /other-task/);
    assert.match(root.textContent, /failed-task/);
    const kind = find(node => node.attributes['aria-label'] === '작업 유형');
    kind.value = 'TODO';
    kind.onchange();
    assert.match(root.textContent, /조건에 맞는 작업이 없습니다/);
    assert.match(root.textContent, /최장 지연1시간 0분작업 실패1건반복 장애1그룹데이터 이상1개 항목/);
    assert.ok(find(node => node.attributes.href === '/admin/system/incidents?status=5xx'));
    assert.equal(requests, 1);
});

test('long queues page locally and selecting the failure summary resets the queue filters', async () => {
    const waiting = Array.from({length:12}, (_, i) => ({...data.waiting[0], id:'queue-' + i, failed:i === 11}));
    let reads = 0;
    const {root, find} = setup(async () => { reads++; return Response.json({...data, waiting}); });
    await tick();
    assert.doesNotMatch(root.textContent, /queue-11/);
    await find(n => n.onclick && n.textContent === '다음 10건').onclick({preventDefault() {}});
    assert.match(root.textContent, /queue-11/);
    find(n => n.textContent === '작업 실패1건').trigger('click');
    assert.doesNotMatch(root.textContent, /queue-10/);
    assert.match(root.textContent, /queue-11/);
    assert.equal(reads, 1);
});

test('retry requires confirmation, prevents duplicate writes, and reloads the queue after conflicts', async () => {
    let allow = false, finish;
    const calls = [];
    const {root, find} = setup(async (path, options) => {
        calls.push([path, options]);
        if (path.endsWith('/token')) return Response.json({token: 'test-token'});
        if (options.method === 'POST') return new Promise(resolve => { finish = resolve; });
        return Response.json(finish ? {...data, waiting: []} : data);
    }, () => allow);
    await tick();
    const retry = find(node => node.textContent === '재시도' && node.onclick);
    const refresh = find(node => node.textContent === '새로고침');
    const click = () => retry.onclick({preventDefault() {}});
    await click();
    assert.equal(calls.length, 1);
    allow = true;
    const pending = click();
    await click();
    await refresh.trigger('click');
    await tick();
    assert.equal(refresh.disabled, true);
    assert.deepEqual(calls.map(([path]) => path), [
        '/api/studio/admin/review', '/api/studio/token', '/api/studio/admin/review/CHAT/failed-task'
    ]);
    assert.equal(calls[2][1].headers['X-XSRF-TOKEN'], 'test-token');
    finish(Response.json({message: '이미 처리했습니다.'}, {status: 409}));
    await pending;
    assert.match(root.textContent, /재시도 실패 · 이미 처리했습니다/);
    assert.match(root.textContent, /대기 또는 실패한 작업이 없습니다/);
    assert.equal(refresh.disabled, false);
});
