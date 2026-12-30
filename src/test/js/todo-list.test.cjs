const {test} = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const {join} = require('node:path');
const vm = require('node:vm');
const script = ['core/client.js', 'todo/list.js'].map(file =>
    readFileSync(join(__dirname, '../../main/resources/static/js', file), 'utf8')).join('\n');
const flush = () => new Promise(resolve => setImmediate(resolve));

class Element {
    constructor(tag = 'div') {
        this.tagName = tag;
        this.children = [];
        this.listeners = {};
        this.dataset = {};
        this.attributes = {};
        this.value = '';
        this.disabled = false;
        this.className = '';
        this.classList = {
            contains: name => this.className.split(' ').includes(name),
            add: name => { if (!this.classList.contains(name)) this.className += ` ${name}`; },
            remove: name => { this.className = this.className.split(' ').filter(part => part !== name).join(' '); },
            toggle: (name, enabled) => {
                if (enabled ?? !this.classList.contains(name)) this.classList.add(name);
                else this.classList.remove(name);
            },
        };
    }
    set innerHTML(value) { throw new Error('Never render todo content as HTML'); }
    set textContent(value) { this.text = value; this.replaceChildren(); }
    get textContent() { return this.text ?? this.children.map(child => child.textContent).join(''); }
    append(...children) { children.forEach(child => { child.parent = this; this.children.push(child); }); }
    replaceChildren(...children) {
        this.children.forEach(child => { child.parent = null; });
        this.children = [];
        this.append(...children);
    }
    replaceWith(child) {
        this.parent.children[this.parent.children.indexOf(this)] = child;
        child.parent = this.parent;
        this.parent = null;
    }
    querySelectorAll(selector) {
        const tags = selector.split(',').map(tag => tag.trim());
        return this.children.flatMap(child => [child, ...child.querySelectorAll('*')])
            .filter(child => selector === '*' || tags.includes(child.tagName));
    }
    setAttribute(name, value) { this.attributes[name] = value; }
    focus() { this.focused = true; }
    addEventListener(type, listener) { (this.listeners[type] ||= []).push(listener); }
    emit(type, extra = {}) {
        if (type === 'click' && this.disabled) return;
        for (const listener of this.listeners[type] || []) listener({target: this, preventDefault() {}, ...extra});
    }
}

const todo = (id = 1, content = '할 일', completed = false) => ({id, content, completed,
    registerTime: '2026-11-17T09:00:00', completedAt: completed ? '2026-11-18T10:00:00' : null});
const page = (list = [], totalPages = list.length ? 1 : 0, totalElements = list.length) => ({list, totalPages, totalElements});

async function setup(reply = async () => ({body: page()}), search = '', hidden = false) {
    const document = new Element();
    const window = new Element();
    window.confirm = () => true;
    const nodes = new Map();
    const tags = {todoCreateForm: 'form', todoContent: 'input', todoDueDate: 'input', todoEndDate: 'input', todoFrequency: 'select', todoDueFilter: 'select'};
    const ids = ['personal-tasks', 'todoSchedule', 'todoScheduleLabel', 'todoPendingPagination', 'todoCompletedPagination',
        ...Object.keys(tags), 'todoDateLabel', 'todoEndField', 'todoDueDateHelp', 'todoMessage'];
    for (const prefix of ['todoPending', 'todoCompleted']) {
        for (const part of ['List', 'Empty', 'Count', 'Previous', 'Next', 'PageNumber', 'Retry']) ids.push(prefix + part);
        tags[prefix + 'List'] = 'ul';
        for (const part of ['Previous', 'Next', 'Retry']) tags[prefix + part] = 'button';
    }
    ids.forEach(id => nodes.set(id, new Element(tags[id])));
    const root = nodes.get('personal-tasks');
    root.hidden = hidden;
    root.append(...ids.filter(id => id !== 'personal-tasks').map(id => nodes.get(id)));
    document.getElementById = id => nodes.get(id);
    document.createElement = tag => new Element(tag);
    const requests = [];
    vm.runInNewContext(script, {
        document, window, location:{search}, URLSearchParams, AbortController,
        fetch: async (url, options) => {
            requests.push({url, options});
            const response = await reply(url, options);
            const status = response.status || 200;
            return {status, ok: status >= 200 && status < 300, json: async () => response.body};
        },
    });
    document.emit('DOMContentLoaded');
    await flush();
    return {nodes, root, window, requests, rows: (completed = false) => {
        if (completed) return nodes.get('todoCompletedList').children;
        return nodes.get('todoPendingList').children;
    }};
}

test('failed inline edits retain the entered content for retry', async () => {
    const ui = await setup(async (url, options) => options.method
        ? {status: 400, body: {message: '수정 실패'}} : {body: page(url.includes('completed=false') ? [todo()] : [])});
    const toggle = ui.rows()[0].children[2];
    const actions = ui.rows()[0].children[3];
    assert.ok(actions.hidden);
    toggle.emit('click');
    assert.equal(toggle.attributes['aria-expanded'], 'true');
    assert.equal(actions.hidden, false);
    actions.children[0].emit('click');
    const form = ui.rows()[0].children[0];
    form.children[0].value = '보존할 수정 내용';
    form.emit('submit');
    await flush();
    assert.equal(form.children[0].value, '보존할 수정 내용');
    assert.equal(form.children[0].disabled, false);
    assert.equal(ui.nodes.get('todoMessage').textContent, '수정 실패');
});

test('a calendar day starts one inclusive period, editable as a period or a single date', async () => {
    let item;
    const ui = await setup(async (url, options) => {
        if (options.method) {
            const payload = JSON.parse(options.body);
            item = {...todo(7, '자료 준비'), ...payload};
            return {body: {result: 7, todo: item}};
        }
        return {body: page(item && url.includes('completed=false') ? [item] : [])};
    }, '?date=2028-02-28');
    const form = ui.nodes.get('todoCreateForm');
    const type = ui.nodes.get('todoFrequency');
    const end = ui.nodes.get('todoEndDate');
    ui.nodes.get('todoContent').value = '자료 준비';
    type.value = 'RANGE';
    type.emit('change');
    assert.equal(ui.nodes.get('todoDateLabel').textContent, '시작일');
    assert.equal(ui.nodes.get('todoEndField').hidden, false);
    assert.equal(end.required, true);
    assert.equal(end.min, '2028-02-28');
    form.emit('submit');
    end.value = '2028-02-27';
    form.emit('submit');
    const writes = () => ui.requests.filter(r => r.options.method);
    assert.equal(writes().length, 0);
    assert.match(ui.nodes.get('todoMessage').textContent, /종료일/);
    end.value = '2028-03-01';
    end.emit('input');
    assert.equal(ui.nodes.get('todoScheduleLabel').textContent, '2028-02-28 ~ 2028-03-01 · 3일');
    form.emit('submit');
    await flush();
    assert.equal(writes().length, 1);
    assert.equal(writes()[0].url, '/api/todo');
    assert.deepEqual(JSON.parse(writes()[0].options.body),
        {content: '자료 준비', startDate: '2028-02-28', dueDate: '2028-03-01'});
    assert.equal(end.value, '');
    assert.equal(end.required, false);
    assert.equal(ui.nodes.get('todoEndField').hidden, true);
    assert.match(ui.rows()[0].textContent, /2028-02-28 ~ 2028-03-01 · 3일/);

    function edit() {
        ui.rows()[0].children[3].children[1].emit('click');
        return ui.rows()[0].children[0];
    }
    const change = edit();
    const [first, last] = change.querySelectorAll('input');
    assert.equal(first.value, '2028-02-28');
    assert.equal(last.value, '2028-03-01');
    last.value = '2028-03-02';
    change.emit('submit');
    await flush();
    assert.equal(writes()[1].url, '/api/todo/7/due-date');
    assert.deepEqual(JSON.parse(writes()[1].options.body), {startDate:'2028-02-28', dueDate:'2028-03-02'});
    const single = edit();
    const [mode] = single.querySelectorAll('select');
    mode.value = '';
    mode.emit('change');
    single.emit('submit');
    await flush();
    assert.deepEqual(JSON.parse(writes()[2].options.body), {dueDate:'2028-02-28'});
    assert.match(ui.rows()[0].textContent, /마감 · 2028-02-28/);
});

test('weekly creation requires a first date and stopping keeps the occurrence visible', async () => {
    let occurrence;
    const ui = await setup(async (url, options) => {
        if (options.method === 'POST') {
            assert.equal(url, '/api/todo/series');
            const payload = JSON.parse(options.body);
            assert.deepEqual(payload, {content: '독서 회고', dueDate: '2026-12-13', frequency: 'WEEKLY'});
            occurrence = {...todo(42, payload.content), ...payload, seriesId: 7, repeatActive: true};
            return {body: {result: 42, todo: occurrence}};
        }
        if (options.method === 'DELETE') {
            assert.equal(url, '/api/todo/series/7');
            occurrence.repeatActive = false;
            return {body: {result: 7}};
        }
        return {body: page(occurrence && url.includes('completed=false') ? [occurrence] : [])};
    });
    const form = ui.nodes.get('todoCreateForm');
    const frequency = ui.nodes.get('todoFrequency');
    const date = ui.nodes.get('todoDueDate');
    ui.nodes.get('todoContent').value = '독서 회고';
    frequency.value = 'WEEKLY';
    frequency.emit('change');
    assert.equal(date.required, true);
    form.emit('submit');
    assert.equal(ui.requests.filter(({options}) => options.method === 'POST').length, 0);
    date.value = '2026-12-13';
    form.emit('submit');
    await flush();
    assert.equal(date.required, false);
    const stop = () => ui.rows()[0].querySelectorAll('button').find(button => button.textContent === '반복 중단');
    stop().emit('click');
    await flush();
    assert.equal(stop(), undefined);
    assert.match(ui.rows()[0].textContent, /매주 반복 · 중단됨/);
});

test('completion moves a row between independently loaded sections and unchecking restores creation order', async () => {
    const items = [todo(2, '새 할 일'), todo(1, '오래된 할 일'), todo(3, '완료한 일', true)];
    const ui = await setup(async (url, options) => {
        if (options.method) {
            const item = items.find(item => item.id === Number(url.split('/')[3]));
            item.completed = JSON.parse(options.body).completed;
            item.completedAt = null;
            if (item.completed) item.completedAt = '2026-11-18T11:00:00';
            return {body: {result: item.id, todo: item}};
        }
        const completed = new URLSearchParams(url.split('?')[1]).get('completed') === 'true';
        const list = items.filter(item => item.completed === completed);
        if (completed) list.sort((a, b) => a.id - b.id);
        return {body: page(list.map(item => ({...item})))};
    });
    assert.equal(ui.rows().length, 2);
    assert.equal(ui.rows(true).length, 1);
    assert.equal(ui.rows()[0].children[1].children.length, 1);
    assert.equal(ui.rows(true)[0].children[1].children[1].dateTime, '2026-11-18T10:00:00');
    ui.rows()[1].children[0].emit('change');
    await flush();
    assert.equal(ui.rows().length, 1);
    assert.equal(ui.rows(true).length, 2);
    assert.equal(ui.rows(true)[0].children[0].id, 'todo-1');
    assert.equal(ui.rows(true)[0].children[1].children[1].dateTime, '2026-11-18T11:00:00');
    assert.match(ui.rows(true)[0].children[1].children[1].textContent, /^완료 · /);
    assert.equal(ui.nodes.get('todoPendingCount').textContent, '1개');
    assert.equal(ui.nodes.get('todoCompletedCount').textContent, '2개');

    ui.rows(true)[0].children[0].emit('change');
    await flush();
    assert.deepEqual(ui.rows().map(row => row.children[0].id), ['todo-2', 'todo-1']);
    assert.equal(ui.rows()[1].children[1].children.length, 1);
    assert.equal(ui.rows(true).length, 1);
    assert.ok(ui.requests.filter(request => !request.options.method).every(request => request.url.includes('size=20&completed=')));
});

test('calendar links prefill the first task only and skip invalid dates', async () => {
    const ui = await setup(async () => ({body: page()}), '?date=2028-02-29');
    assert.equal(ui.nodes.get('todoDueDate').value, '2028-02-29');
    assert.match(ui.nodes.get('todoScheduleLabel').textContent, /2028-02-29/);
    assert.equal(ui.nodes.get('todoPendingPagination').hidden, true);
    ui.nodes.get('todoContent').value = '윤일 자료 준비';
    ui.nodes.get('todoCreateForm').emit('submit');
    await flush();
    const request = ui.requests.find(r => r.options.method === 'POST');
    assert.equal(JSON.parse(request.options.body).dueDate, '2028-02-29');
    assert.equal(ui.nodes.get('todoDueDate').value, '');
    assert.equal(ui.nodes.get('todoSchedule').open, false);
    const invalid = await setup(undefined, '?date=2027-02-29');
    assert.equal(invalid.nodes.get('todoDueDate').value, '');
});

test('the group and focus tabs defer personal requests until the first visit', async () => {
    const ui = await setup(undefined, '', true);
    assert.equal(ui.requests.length, 0);
    ui.root.hidden = false;
    ui.window.emit('hashchange');
    await flush();
    assert.equal(ui.requests.length, 2);
    ui.window.emit('hashchange');
    assert.equal(ui.requests.length, 2);
});
