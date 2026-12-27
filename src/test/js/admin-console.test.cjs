const {test} = require('node:test');
const assert = require('node:assert/strict');
const {Element, run, tick} = require('./admin-fixture.cjs');

function admin(search, respond) {
    const root = new Element();
    const links = ['overview', 'performance', 'resources', 'jobs', 'traces'].map(key =>
        Object.assign(new Element(), {hash: '#' + key}));
    const calls = [];
    const location = {search, hash: ''};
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
    run(context, 'studio/kit', 'admin/diagnostics', 'admin/operations');
    return {
        root, calls,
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
    const console = admin('', path => path.endsWith('/ops') ? delayed : []);
    await console.select('#jobs');
    await tick();
    assert.match(console.root.textContent, /등록된 예약 작업이 없습니다/);
    complete({
        alerts: [], flags: {}, maintenance: {}, audits: [], audience: {usage: {}},
        routes: [], builds: [], sizes: [], search: []
    });
    await tick();
    assert.deepEqual(console.active(), ['#jobs']);
    assert.match(console.root.textContent, /스케줄러/);
    assert.deepEqual(console.calls, ['/api/studio/admin/ops', '/api/studio/admin/jobs']);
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
