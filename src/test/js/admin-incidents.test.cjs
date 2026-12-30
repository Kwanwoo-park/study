const {test} = require('node:test');
const assert = require('node:assert/strict');
const {Element, run} = require('./admin-fixture.cjs');

function historyPage(ips, fetch) {
    const rows = ips.map((requestGroup, i) => {
        const button = new Element();
        button.replaceWith = text => button.result = text;
        button.dataset = {incidentId: String(i + 1), requestGroup};
        return button;
    });
    run({
        document: {querySelectorAll: selector => selector.includes('[data-request-group]') ? rows : []},
        fetch,
    }, 'core/client', 'admin/system-incident-history');
    return rows;
}

test('locations load only on demand and concurrent clicks for the same IP share a result', async () => {
    const pending = Promise.withResolvers();
    const requests = [];
    const rows = historyPage(['192.0.2.10', '192.0.2.10', '192.0.2.11'], url => {
        requests.push(url);
        return pending.promise;
    });
    assert.deepEqual(requests, []);
    const first = rows[0].click();
    assert.ok(rows[0].disabled && rows[1].disabled && !rows[2].disabled);
    await rows[1].click();
    pending.resolve(Response.json({displayName: '대한민국 · 서울'}));
    await first;
    assert.deepEqual(requests, ['/api/admin/system/incidents/1/location']);
    assert.deepEqual(rows.map(row => row.result), ['· 대한민국 · 서울', '· 대한민국 · 서울', undefined]);
});

test('a failed or rate-limited lookup allows manual retry without querying the rest of the page', async () => {
    let attempts = 0;
    const [button] = historyPage(['192.0.2.10', '192.0.2.11'], async () => {
        if (++attempts === 1) return new Response(null, {status: 429, headers: {'Retry-After': '60'}});
        if (attempts === 2) throw new Error('offline');
        return Response.json({displayName: '내부 네트워크'});
    });
    await button.click();
    assert.equal(attempts, 1);
    assert.match(button.textContent, /요청 제한/);
    await button.click();
    assert.equal(button.disabled, false);
    assert.match(button.textContent, /다시 조회/);
    await button.click();
    assert.equal(button.result, '· 내부 네트워크');
    assert.equal(attempts, 3);
});

test('incident history acknowledges one or all records and reloads the current filter and page', async () => {
    const single = new Element(), all = new Element();
    single.dataset.acknowledge = '27';
    all.dataset = {acknowledge: 'all', pendingCount: '2'};
    const requests = [], messages = [];
    let confirmAll = false, reloads = 0, ok = true;
    run({
        document: {querySelectorAll: selector => selector === 'button[data-acknowledge]' ? [single, all] : []},
        window: {confirm: () => confirmAll, alert: text => messages.push(text), location: {reload() { reloads++; }}},
        fetch: async (url, options) => {
            requests.push([url, options.method]);
            return {ok, json: async () => ok ? {result: 1} : {result: -1, message: '확인 처리 실패'}};
        },
    }, 'core/client', 'admin/system-incident-history');
    await all.click();
    assert.equal(requests.length, 0);
    await single.click();
    assert.equal(reloads, 1);
    confirmAll = true;
    ok = false;
    await all.click();
    assert.equal(all.disabled, false);
    assert.deepEqual(messages, ['확인 처리 실패']);
    ok = true;
    await all.click();
    assert.equal(reloads, 2);
    assert.deepEqual(requests, [
        ['/api/admin/system/incidents/27/acknowledge', 'PATCH'],
        ['/api/admin/system/incidents/acknowledge-all', 'PATCH'],
        ['/api/admin/system/incidents/acknowledge-all', 'PATCH'],
    ]);
});

test('automatic admin reads wait for Retry-After and retry at most once', async () => {
    const delays = [];
    const limited = {status: 429, headers: new Map([['Retry-After', '1']])};
    const unavailable = {status: 503};
    const responses = [limited, limited, unavailable, limited];
    const context = run({
        fetch: async () => responses.shift(),
        setTimeout(callback, delay) { delays.push(delay); callback(); }
    }, 'core/client', 'common/read');
    assert.equal(await context.fetchRead('/api/admin/report'), limited);
    assert.equal(await context.fetchRead('/api/admin/report'), unavailable);
    assert.equal(await context.StudyClient.request('/api/admin/system/incidents/1/acknowledge',
        {method: 'PATCH', retryBurst: true}), limited);
    assert.deepEqual(delays, [1000]);
    assert.equal(responses.length, 0);
});
