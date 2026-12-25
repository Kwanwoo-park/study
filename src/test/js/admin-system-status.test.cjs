const {test} = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const {join} = require('node:path');
const vm = require('node:vm');

test('the server status response supplies the deployment version on the dashboard', () => {
    const scripts = join(__dirname, '../../main/resources/static/js/admin');
    const element = {};
    const context = vm.createContext({window: {addEventListener() {}}, document: {getElementById: () => element}});
    vm.runInContext(readFileSync(join(scripts, '../common/format.js'), 'utf8'), context);
    vm.runInContext(readFileSync(join(scripts, 'system-status.js'), 'utf8'), context);
    context.renderDeployment({commit: '123456789abcdef', dirty: true, startedAt: '2026-12-12T08:00:00'});
    assert.match(element.textContent, /실행 버전 123456789abc · 빌드 당시 미커밋 변경 포함 · 서버 시작/);
});

function dashboard(globals = {}) {
    const context = vm.createContext({window: {addEventListener() {}}, ...globals});
    vm.runInContext(readFileSync(join(__dirname, '../../main/resources/static/js/admin/system-status.js'), 'utf8'), context);
    return context;
}

test('live and summary graphs use actual timestamps and break both the line and fill at missing samples', () => {
    const {resourceSeries} = dashboard();
    for (const interval of [1000, 30000]) {
        const end = interval * 60;
        const rows = [-1, 0, 1, 2, 3, 4, 59, 60, 61].map(i => ({sampledAt: i * interval, cpuPercent: i === 2 ? null : 25}));
        const chart = resourceSeries(rows, 'cpuPercent', end, interval);
        assert.equal(chart.points.length, 6);
        assert.equal(chart.line, 'M0 150L16.67 150M50 150L66.67 150M983.33 150L1000 150');
        assert.equal(chart.fill.match(/Z/g).length, 3);
        assert.equal(resourceSeries(rows, 'heapPercent', end, interval).line, '');
        assert.equal(resourceSeries([{sampledAt: end, diskPercent: 0}], 'diskPercent', end, interval).line, 'M1000 200');
    }
});

test('recent readings expire after a minute and a fresh baseline replaces readings from another instance', () => {
    const {mergeSystemReadings} = dashboard();
    const a = {sampledAt: 1000}, b = {sampledAt: 2000}, c = {sampledAt: 62000};
    const first = {sampledAt: 2000, recentHistory: [a, b], resourceHistory: [b], redis: {available: true}};
    const update = mergeSystemReadings(first, {since: 2000, sampledAt: 62000, recentHistory: [c]});
    assert.deepEqual(update.recentHistory, [b, c]);
    assert.equal(update.redis, first.redis);
    assert.deepEqual(first.recentHistory, [a, b]);
    const restarted = mergeSystemReadings(update, {sampledAt: 1000, recentHistory: [a]});
    assert.deepEqual(restarted.recentHistory, [a]);
});

test('separate resource graphs distinguish occupied storage, unavailable memory and Redis bytes', () => {
    const {resourceView} = dashboard();
    const row = {sampledAt: 60000, cpuPercent: 10, processPercent: 4, diskPercent: 80, memoryPercent: null, heapPercent: 25};
    const data = {
        sampledAt: 60000, recentHistory: [row], resourceHistory: [{...row, sampledAt: 30000}, row],
        cpu: {cores: 4, systemPercent: 10, processPercent: 4},
        disk: {totalBytes: 100, usedBytes: 80, usedPercent: 80},
        memory: {usedBytes: 0, totalBytes: 0, usedPercent: null}, jvm: {heapUsedPercent: 25},
        redis: {available: false}
    };
    const live = resourceView(data, 60);
    assert.equal(live.cpu.chart.line, 'M1000 180');
    assert.equal(live.cpu.process.line, 'M1000 192');
    assert.equal(live.disk.warning, true);
    assert.equal(live.memory.values['사용 중'], '—');
    assert.equal(live.heap.chart.line, 'M1000 150');
    assert.equal(live.redis.chart.line, '');
    data.disk = {totalBytes: 0, usedPercent: null};
    data.redis = {available: true, sampledAt: 60000, usedBytes: 1536, rssBytes: 2048,
        history: [{sampledAt: 30000, usedBytes: 1024}, {sampledAt: 60000, usedBytes: 1536}]};
    const summary = resourceView(data, 1800);
    assert.equal(summary.cpu.chart.points.length, 2);
    assert.equal(summary.disk.reading, '—');
    assert.equal(summary.disk.warning, false);
    assert.equal(summary.redis.chart.line, 'M983.33 100L1000 50');
    assert.equal(summary.redis.scale, '2 KB');
    assert.equal(summary.redis.reading, '1.5 KB');
});

test('one-second refreshes skip queue queries, stop when paused or hidden and retry failed requests', async () => {
    let time = 100000, timer, fail = false;
    const paths = [], rendered = [], errors = [];
    const {systemPoller} = dashboard({
        Date: {now: () => time},
        setTimeout: (fn, delay) => { timer = {fn, delay}; },
        clearTimeout: () => { timer = null; },
        async readJson(url) {
            paths.push(url);
            if (fail) throw Error('offline');
            return {result: 1, sampledAt: time, recentHistory: [], ...(url.endsWith('/status') ? {resourceHistory: []} : {})};
        }
    });
    const start = systemPoller((data, summary) => rendered.push(summary), error => errors.push(error));
    async function tick() {
        time += timer.delay;
        await timer.fn();
    }
    start(true, true);
    await tick();
    assert.equal(timer.delay, 1000);
    await tick();
    assert.deepEqual(paths, ['/api/admin/system/status', '/api/admin/system/performance?since=100000']);
    start(true, false);
    assert.equal(timer.delay, 29000);
    await tick();
    assert.deepEqual(rendered, [true, false, true]);
    assert.equal(timer.delay, 30000);
    start(false, false);
    assert.equal(timer, null);
    start(true, true);
    fail = true;
    await tick();
    assert.equal(errors.length, 1);
    assert.equal(timer.delay, 5000);
    fail = false;
    const pending = tick();
    start(false, true);
    await pending;
    assert.equal(timer, null);
    assert.equal(rendered.length, 3);
    time += 60000;
    start(true, true);
    await tick();
    assert.equal(paths.at(-1), '/api/admin/system/status');
});
