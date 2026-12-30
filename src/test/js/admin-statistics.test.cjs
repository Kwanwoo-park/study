const {test} = require('node:test');
const assert = require('node:assert/strict');
const {Element, setupOperations, tick} = require('./admin-fixture.cjs');
const {createStatistics} = require('../../main/resources/static/js/admin/ops-statistics.mjs');

test('refresh retains filters and the latest results while a failed refresh is retried', async () => {
    const route = {calls:5, failed:1, limited:0, averageMs:9, p95:12, p99:30};
    const data = {
        at:'2026-12-29T12:00:00', sizes:[], builds:[], slow:[], search:[],
        routes:[{...route, route:'GET /orders'}, {...route, route:'POST /orders'}]
    };
    let attempts = 0, finish;
    const context = {
        document:{createElement: () => new Element()},
        async fetch(path) {
            assert.equal(path, '/api/studio/admin/ops/performance');
            attempts++;
            if (attempts === 1) return Response.json(data);
            if (attempts === 2) return Response.json({message:'일시 오류'}, {status:503});
            return new Promise(resolve => { finish = resolve; });
        }
    };
    setupOperations(context);
    const root = new Element();
    root.append(...await createStatistics(context).performance());
    const nodes = node => [node, ...node.children.filter(n => n instanceof Element).flatMap(nodes)];
    const field = label => nodes(root).find(n => n.attributes['aria-label'] === label);
    const refresh = nodes(root).find(n => n.onclick && n.textContent === '새로고침');
    const click = () => refresh.onclick({preventDefault() {}});
    const search = field('API 경로 검색');
    search.value = 'orders';
    field('정렬 기준').value = 'p95';
    field('응답 구분').value = 'failed';
    search.oninput();
    await click();
    assert.match(root.textContent, /이전 결과 표시 중.*일시 오류.*GET \/orders/);
    const retry = click();
    await tick();
    assert.equal(refresh.disabled, true);
    search.value = 'post';
    search.oninput();
    finish(Response.json({...data, routes:[
        {...route, route:'POST /ok', failed:0},
        {...route, route:'GET /orders'},
        {...route, route:'POST /slow', p95:400},
        {...route, route:'POST /slower', p95:500}
    ]}));
    await retry;
    assert.equal(field('API 경로 검색'), search);
    assert.match(root.textContent, /4개 경로 중 2개 표시.*POST \/slower.*POST \/slow/);
    assert.doesNotMatch(root.textContent, /이전 결과 표시 중|일시 오류|GET \/orders|POST \/ok/);
    assert.equal(attempts, 3);
});
