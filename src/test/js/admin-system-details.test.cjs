const {test} = require('node:test');
const assert = require('node:assert/strict');
const {Element, run, tick} = require('./admin-fixture.cjs');

function setup(respond) {
    const ids = ['system-details', 'system-details-title', 'system-details-description',
        'system-details-close', 'system-details-controls', 'system-details-content'];
    const elements = Object.fromEntries(ids.map(id => [id, new Element()]));
    elements['system-details'].hidden = true;
    const calls = [];
    const document = Object.assign(new Element(), {
        activeElement: new Element(),
        getElementById: id => elements[id] || elements['system-details-controls'].children.find(child => child.id === id),
        createElement: () => new Element(),
        createTextNode: text => ({textContent: text})
    });
    let timer = null;
    const context = {document, window: new Element(), URLSearchParams, AbortController,
        setTimeout(fn, delay) { timer = {fn, delay}; return timer; },
        clearTimeout(id) { if (timer === id) timer = null; },
        formatBytes: value => `${value}B`,
        fetch: async (url, {signal}) => {
            calls.push(url);
            const body = await respond(url, signal);
            return {ok: body !== null, status: body === null ? 403 : 200, json: async () => body};
        }};
    run(context, 'core/client', 'core/ui', 'admin/system-details', 'admin/system-status');
    return {context, elements, calls, timer: () => timer};
}

test('process refresh keeps the selected order and scroll position, and distinguishes zero from unknown CPU', async () => {
    let measured = false;
    const app = setup(() => ({process: {
        totalCount: 105, sampledAt: 3000, cores: 4, cpuWindowMillis: measured ? 3000 : 0,
        processes: [
            {pid: 2, name: '<java>', cpuPercent: measured ? 21.7 : null, memoryBytes: 1024},
            {pid: 3, name: 'idle', cpuPercent: measured ? 0 : null, memoryBytes: 512},
            {pid: 4, name: 'unknown', cpuPercent: null, memoryBytes: 256}
        ]
    }}));
    app.context.openSystemDetails('processes', 'cpu');
    await tick();
    const controls = app.elements['system-details-controls'];
    const content = app.elements['system-details-content'];
    assert.equal(app.calls[0], '/api/admin/system/processes?sort=cpu');
    assert.match(controls.textContent, /CPU 첫 측정 중/);
    assert.equal(app.timer().delay, 3000);
    measured = true;
    content.scrollTop = 50;
    const sort = controls.children[0];
    await app.timer().fn();
    assert.equal(controls.children[0], sort);
    assert.equal(content.scrollTop, 50);
    assert.match(content.textContent, /<java>21.7%1024B.*idle0%512B.*unknown—256B/);
    sort.value = 'memory';
    sort.trigger('change');
    await tick();
    assert.equal(app.calls.at(-1), '/api/admin/system/processes?sort=memory');
    assert.equal(content.scrollTop, 0);
    app.context.closeSystemDetails();
    assert.equal(app.timer(), null);
});

test('hidden process views cancel requests and late replies cannot restart polling', async () => {
    const pending = [];
    const app = setup((url, signal) => new Promise(resolve => pending.push({signal, resolve})));
    const {document, openSystemDetails, closeSystemDetails} = app.context;
    openSystemDetails('processes', 'memory');
    assert.equal(app.calls[0], '/api/admin/system/processes?sort=memory');
    document.hidden = true;
    document.trigger('visibilitychange');
    assert.equal(pending[0].signal.aborted, true);
    document.hidden = false;
    document.trigger('visibilitychange');
    assert.equal(pending.length, 2);
    closeSystemDetails();
    assert.equal(pending[1].signal.aborted, true);
    for (const read of pending) read.resolve({process: {processes: []}});
    await tick();
    assert.equal(app.timer(), null);
    assert.equal(app.elements['system-details'].hidden, true);
});

test('disk card navigates folders and pages with bounded requests', async () => {
    const roots = [
        {id: 'project', label: '실행 프로젝트'},
        {id: 'filesystem', label: '파일시스템 루트 (/)'},
        {id: 'optional', label: '추가 설치 프로그램 (/opt)'}
    ];
    const app = setup(url => {
        const query = new URL(url, 'https://example.test').searchParams;
        return {disk: {roots, root: query.get('root'),
            path: query.get('path'), page: Number(query.get('page')), pageSize: 100,
            totalCount: query.get('path') ? 1 : 101,
            entries: [{name: 'folder', directory: true, sizeBytes: 0, modifiedAt: null}]}};
    });
    app.context.openSystemDetails('disk');
    await tick();
    const rows = app.elements['system-details-content'].children[0].children;
    rows[1].trigger('click');
    await tick();
    assert.match(app.calls[1], /path=folder/);
    const back = app.elements['system-details-controls'].children[1];
    back.trigger('click');
    await tick();
    const paging = app.elements['system-details-content'].children[1];
    paging.children[2].trigger('click');
    await tick();
    assert.match(app.calls[3], /page=1/);

    const selector = app.elements['system-details-controls'].children[0];
    assert.deepEqual(selector.children.map(option => option.value), ['project', 'filesystem', 'optional']);
    selector.value = 'filesystem';
    selector.trigger('change');
    await tick();
    assert.match(app.calls[4], /root=filesystem&path=&page=0$/);

    app.elements['system-details-content'].children[0].children[1].trigger('click');
    await tick();
    const filesystemSelector = app.elements['system-details-controls'].children[0];
    filesystemSelector.value = 'optional';
    filesystemSelector.trigger('change');
    await tick();
    assert.match(app.calls[6], /root=optional&path=&page=0$/);
});

test('disk roots remain selectable when a folder cannot be listed', async () => {
    const roots = [{id: 'project', label: '실행 프로젝트'}, {id: 'filesystem', label: '파일시스템 루트 (/)'}];
    const app = setup(url => {
        const query = new URL(url, 'https://example.test').searchParams;
        if (query.get('path') === 'unavailable') return null;
        return {disk: {roots, root: query.get('root'), path: '', page: 0, pageSize: 100, totalCount: 1,
            entries: [{name: 'unavailable', directory: true, sizeBytes: 0, modifiedAt: null}]}};
    });
    app.context.openSystemDetails('disk');
    await tick();
    app.elements['system-details-content'].children[0].children[1].trigger('click');
    await tick();
    assert.match(app.elements['system-details-content'].children[0].textContent, /불러오지 못했습니다/);

    const selector = app.elements['system-details-controls'].children[0];
    selector.value = 'filesystem';
    selector.trigger('change');
    await tick();
    assert.match(app.calls[2], /root=filesystem&path=&page=0$/);
    assert.equal(app.elements['system-details-controls'].children[0].value, 'filesystem');
});
