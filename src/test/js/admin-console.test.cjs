const {test} = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const {join} = require('node:path');
const vm = require('node:vm');

const scripts = ['studio/kit', 'admin/diagnostics', 'admin/operations'].map(name =>
    readFileSync(join(__dirname, '../../main/resources/static/js', name + '.js'), 'utf8'));
const settle = () => new Promise(setImmediate);

class Element {
    children = [];
    append(...nodes) { this.children.push(...nodes); }
    replaceChildren(...nodes) { this.children = nodes; }
    setAttribute(name, value) { this[name] = value; }
    removeAttribute(name) { delete this[name]; }
    set textContent(value) { this.replaceChildren(value); }
    get textContent() { return this.children.map(node => node.textContent ?? node).join(''); }
}

function admin(search, respond) {
    const root = new Element();
    const links = ['overview', 'performance', 'resources', 'jobs', 'traces'].map(key =>
        Object.assign(new Element(), {hash: '#' + key}));
    const calls = [];
    const location = {search, hash: ''};
    const context = vm.createContext({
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
    });
    context.window = context;
    context.addEventListener = (name, callback) => context[name] = callback;
    scripts.forEach(script => vm.runInContext(script, context));
    return {
        root, calls,
        active: () => links.filter(link => link['aria-current']).map(link => link.hash),
        select(hash) { location.hash = hash; return context.hashchange(); }
    };
}

test('a bug-report link requests just the matching trace and keeps the other tools idle', async () => {
    const trace = '1e702f9e-3687-448b-8307-0938e61bc924';
    const console = admin('?trace=' + trace, () => ({steps: [], dropped: 0, storageErrors: 0}));
    await settle();
    assert.deepEqual(console.active(), ['#traces']);
    assert.deepEqual(console.calls, ['/api/studio/admin/traces?id=' + trace]);
    assert.match(console.root.textContent, /기록이 없습니다/);
});

test('switching admin tabs ignores a late response and does not launch unrelated diagnostics', async () => {
    let complete;
    const delayed = new Promise(resolve => complete = resolve);
    const console = admin('', path => path.endsWith('/ops') ? delayed : []);
    await console.select('#jobs');
    await settle();
    assert.match(console.root.textContent, /등록된 예약 작업이 없습니다/);
    complete({
        alerts: [], flags: {}, maintenance: {}, audits: [], audience: {usage: {}},
        routes: [], builds: [], sizes: [], search: []
    });
    await settle();
    assert.deepEqual(console.active(), ['#jobs']);
    assert.match(console.root.textContent, /스케줄러/);
    await console.select('#performance');
    assert.match(console.root.textContent, /배포별 비교/);
    await console.select('#overview');
    assert.match(console.root.textContent, /기능 관리/);
    assert.deepEqual(console.calls, ['/api/studio/admin/ops', '/api/studio/admin/jobs',
        '/api/studio/admin/ops', '/api/studio/admin/ops']);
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
    vm.runInNewContext(readFileSync(join(__dirname, '../../main/resources/static/js/admin/console.js'), 'utf8'), {
        document: {getElementById: () => directory, querySelector: () => link}
    });
    let prevented = 0;
    const event = {button: 0, preventDefault() { prevented++; }};
    click(event);
    toggle();
    assert.equal(link['aria-expanded'], 'true');
    assert.equal(focus, 1);
    click(event);
    toggle();
    assert.equal(link['aria-expanded'], 'false');
    assert.equal(prevented, 2);
});
