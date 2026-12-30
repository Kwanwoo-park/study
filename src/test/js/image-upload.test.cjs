const { test } = require('node:test');
const assert = require('node:assert/strict');
const { readFileSync } = require('node:fs');
const { join } = require('node:path');
const vm = require('node:vm');

const scripts = join(__dirname, '../../main/resources/static/js');
const helper = readFileSync(join(scripts, 'common/image-upload.js'), 'utf8');

function deferred() {
    let resolve;
    const promise = new Promise(yes => { resolve = yes; });
    return { promise, resolve };
}

function transientFile(name = 'photo.jpg', gate = null) {
    let available = true;
    return {
        name, type: 'image/jpeg', size: 3, lastModified: 1234,
        release() { available = false; },
        async arrayBuffer() {
            if (gate) await gate.promise;
            if (!available) throw new Error('picker handle released');
            return Uint8Array.from([255, 216, 217]).buffer;
        },
    };
}

function loadHelper() {
    const context = vm.createContext({ File, Blob, FormData });
    context.window = context;
    vm.runInContext(helper, context);
    return context.ImageUpload;
}

test('snapshot preserves the binary and metadata after the picker reference disappears', async () => {
    const upload = loadHelper();
    const source = transientFile();
    const snapshots = await upload.snapshotFiles([source]);
    source.release();
    const data = upload.buildFormData(snapshots);
    const file = data.get('file');
    assert.equal(file.type, 'image/jpeg');
    assert.equal(file.lastModified, 1234);

    // Exercise actual multipart serialization, not console output of FormData.
    const request = new Request('https://example.test/upload', { method: 'POST', body: data });
    assert.match(request.headers.get('Content-Type'), /multipart\/form-data; boundary=/);
    const received = await request.formData();
    assert.equal(received.get('file').name, 'photo.jpg');
    assert.deepEqual([...new Uint8Array(await received.get('file').arrayBuffer())], [255, 216, 217]);
    assert.notEqual(upload.buildFormData(snapshots), data);
});

// Small DOM/event double for running the actual page scripts without a server.
class Element {
    constructor() {
        this.children = [];
        this.listeners = {};
        this.dataset = {};
        this.style = {};
        this.value = '';
        this.className = '';
        this.innerText = '';
        this.files = [];
        this.disabled = false;
        this.classList = {
            add: (...names) => { this.className = [...new Set([...this.className.split(' '), ...names])].join(' '); },
            remove: (...names) => { this.className = this.className.split(' ').filter(n => !names.includes(n)).join(' '); },
            toggle: (name, force) => {
                const on = force ?? !this.className.split(' ').includes(name);
                this.classList[on ? 'add' : 'remove'](name);
                return on;
            },
        };
    }
    addEventListener(type, listener) { (this.listeners[type] ||= []).push(listener); }
    async emit(type) {
        for (const listener of this.listeners[type] || []) await listener({ preventDefault() {} });
    }
    click() { return this.emit('click'); }
    append(...items) { items.forEach(item => { item.parent = this; this.children.push(item); }); }
    insertBefore(item) { this.append(item); }
    remove() { if (this.parent) this.parent.children = this.parent.children.filter(item => item !== this); }
    setAttribute() {}
    matches(selector) {
        if (selector === 'button[type="submit"]') return this.type === 'submit';
        if (selector === '[data-existing-url]') return !!this.dataset.existingUrl;
        return selector.startsWith('.') && this.className.split(' ').includes(selector.slice(1));
    }
    querySelectorAll(selector) {
        return this.children.flatMap(child => [
            ...(child.matches(selector) ? [child] : []), ...child.querySelectorAll(selector),
        ]);
    }
    querySelector(selector) { return this.querySelectorAll(selector)[0] || null; }
}

function loadPage(path, globals = {}) {
    const nodes = new Map();
    const element = id => {
        if (!nodes.has(id)) nodes.set(id, new Element());
        return nodes.get(id);
    };
    const docEvents = {};
    const calls = [], alerts = [], messages = [];
    const submit = element('submit');
    submit.type = 'submit';
    element('diaryForm').append(submit);
    element('flag').value = 'false';
    element('room').value = 'room-1';
    const document = {
        body: new Element(),
        getElementById: element,
        querySelector: selector => selector.startsWith('#') ? element(selector.slice(1))
            : ['.container', '.imgGrid', '.imgDiv'].includes(selector) ? element(selector.slice(1)) : null,
        createElement: () => new Element(),
        addEventListener: (type, callback) => { docEvents[type] = callback; },
    };
    const socket = { connected: true, heartbeat: {}, connect() {}, send: (url, headers, body) => messages.push(JSON.parse(body)) };
    const context = vm.createContext({
        File, Blob, FormData, document,
        console: { log() {}, debug() {}, info() {}, error() {} },
        URL: { createObjectURL: () => 'blob:preview', revokeObjectURL() {} },
        alert: message => alerts.push(message),
        location: { reload() {}, replace() {} },
        addEventListener() {},
        SockJS: function() {}, Stomp: { over: () => socket },
        setTimeout() {}, clearTimeout() {},
        fetch: async (url, options) => {
            calls.push({ url, ...options });
            return { ok: true, json: async () => ({ result: 1, imgSrc: '/test.jpg', messageId: 'test', list: ['/test.jpg'], imageUrls: ['/test.jpg'] }) };
        },
        ...globals,
    });
    context.window = context;
    vm.runInContext(helper, context);
    for (const file of ['core/client.js', 'core/ui.js']) {
        vm.runInContext(readFileSync(join(scripts, file), 'utf8'), context);
    }
    if (path === 'chat/chat.js') {
        for (const file of ['common/read.js', 'chat/message-view.js', 'chat/sender.js']) {
            vm.runInContext(readFileSync(join(scripts, file), 'utf8'), context);
        }
    }
    if (path.endsWith('.mjs')) Object.assign(context, require(join(scripts, path)));
    else vm.runInContext(readFileSync(join(scripts, path), 'utf8'), context, {filename: path});
    if (docEvents.DOMContentLoaded) docEvents.DOMContentLoaded();
    return { context, element, calls, alerts, messages, docEvents };
}

test('diary Cmd/Ctrl+S submits the same form for writing and editing without repeating the save', async () => {
    for (const [modifier, id, endpoint, method] of [
        ['metaKey', '', '/api/diary/write', 'POST'],
        ['ctrlKey', '42', '/api/diary/update', 'PATCH'],
    ]) {
        const page = loadPage('diary/write.js');
        const form = page.element('diaryForm');
        form.dataset.diaryId = id;
        page.element('title').value = '오늘의 일기';
        page.element('content').value = '저장할 본문';
        let submitted;
        let prevented = 0;
        page.element('submit').addEventListener('click', () => { submitted = form.emit('submit'); });
        const shortcut = { key: 's', [modifier]: true, preventDefault: () => prevented++ };

        page.docEvents.keydown({ ...shortcut, shiftKey: true });
        assert.equal(prevented, 0);
        page.docEvents.keydown({ ...shortcut, repeat: true });
        assert.equal(prevented, 1);
        assert.equal(submitted, undefined);

        page.docEvents.keydown(shortcut);
        await submitted;
        assert.equal(prevented, 2);
        assert.equal(page.calls.length, 1);
        assert.equal(page.calls[0].url, endpoint);
        assert.equal(page.calls[0].method, method);
        const payload = JSON.parse(page.calls[0].body);
        assert.equal(payload.title, '오늘의 일기');
        assert.equal(Object.hasOwn(payload, 'visibility'), false);
        assert.equal(page.context.location.href, '/diary/list');
    }
});

test('diary guards unsaved text and photos, but does not prompt after successful save', async () => {
    const events = {};
    let prompts = 0;
    let textSaved = false;
    const page = loadPage('diary/write.js', {
        confirm() { prompts++; return false; },
        TextDraft: {bind: () => ({hasUnsavedChanges: () => !textSaved, clear() {}})},
        addEventListener(type, listener) { events[type] = listener; },
    });
    const back = page.element('diaryListLink');
    const beforeUnload = () => {
        let prevented = false;
        events.beforeunload({preventDefault() { prevented = true; }});
        return prevented;
    };
    page.element('content').value = '편집 중';
    await back.click();
    assert.equal(prompts, 1);
    assert.equal(beforeUnload(), true);
    textSaved = true;
    await back.click();
    assert.equal(prompts, 1);
    assert.equal(beforeUnload(), false);
    const input = page.element('imageInput');
    input.files = [transientFile()];
    await input.emit('change');
    await back.click();
    assert.equal(prompts, 2);
    assert.equal(beforeUnload(), true);
    let stayed = false;
    page.element('record-tabs').listeners.click[0]({
        target: {closest: () => ({href: '/memos'})},
        preventDefault() { stayed = true; }
    });
    assert.equal(stayed, true);
    assert.equal(prompts, 3);
    await page.element('diaryForm').emit('submit');
    assert.equal(beforeUnload(), false);
});

test('diary retries only upload newly selected photos, preserving their order with an empty body', async () => {
    const uploads = [], writes = [];
    const page = loadPage('diary/write.js', {fetch: async (path, {body}) => {
        if (path.endsWith('/upload')) {
            const names = body.getAll('file').map(file => file.name);
            uploads.push(names);
            return {ok: true, json: async () => ({result: 1, imageUrls: names})};
        }
        writes.push(JSON.parse(body));
        return {ok: true, json: async () => ({result: writes.length === 1 ? -1 : 1})};
    }});
    page.element('title').value = '사진';
    const input = page.element('imageInput');
    for (const name of ['a.jpg', 'b.jpg']) {
        input.files = [transientFile(name)];
        await input.emit('change');
        await page.element('diaryForm').emit('submit');
    }
    assert.deepEqual(uploads, [['a.jpg'], ['b.jpg']]);
    assert.equal(writes[1].content, '');
    assert.deepEqual(writes[1].images, [{imageUrl: 'a.jpg'}, {imageUrl: 'b.jpg'}]);
});

test('collection accepts just a photo and reuses it after a failed save', async () => {
    let uploads = 0;
    const saves = [];
    const page = loadPage('collection/save.js', {fetch: async (path, {body}) => {
        if (path.endsWith('/img')) {
            uploads++;
            return {ok: true, json: async () => ({result: 1, imgSrc: '/stored.jpg'})};
        }
        saves.push(JSON.parse(body));
        return {ok: true, json: async () => ({result: saves.length === 1 ? -1 : 1})};
    }});
    page.element('upload').files = [transientFile()];
    await page.context.fnLoad();
    await page.context.fnSave();
    await page.context.fnSave();
    assert.equal(uploads, 1);
    assert.equal(saves.length, 2);
    assert.deepEqual(saves[1], {url: '', description: '', imgSrc: '/stored.jpg'});
});

test('diary deletion blocks concurrent saves and preserves the draft until successful retry', async () => {
    const first = deferred();
    const calls = [];
    let cleared = 0;
    const page = loadPage('diary/write.js', {
        confirm: () => true,
        TextDraft: {bind: () => ({clear() { cleared++; }})},
        fetch(url, {method}) {
            calls.push([url, method]);
            return calls.length === 1 ? first.promise : {ok: true, json: async () => ({})};
        },
    });
    const form = page.element('diaryForm');
    form.dataset.diaryId = '42';
    const remove = page.element('diaryDeleteButton');
    const pending = remove.click();
    assert.equal(page.element('submit').disabled, true);
    await form.emit('submit');
    assert.deepEqual(calls, [['/api/diary/42', 'DELETE']]);

    first.resolve({ok: false, json: async () => ({message: '다시 시도'})});
    await pending;
    assert.equal(cleared, 0);
    assert.equal(page.element('diaryMessage').textContent, '다시 시도');
    assert.equal(remove.disabled, false);
    await remove.click();
    assert.equal(cleared, 1);
    assert.equal(page.context.location.href, '/diary/list');
});

test('paid post publishing includes the selected payout account and changing price creates a new publish ID', async () => {
    const page = loadPage('board/write.js');
    const {context, element} = page;
    const attempts = [];
    context.crypto = {randomUUID: () => 'attempt-' + attempts.length};
    context.fetch = async (url, {body}) => {
        attempts.push(body);
        return {ok: false, json: async () => ({message: 'fixture'})};
    };
    const input = element('upload');
    input.files = [transientFile('paid.jpg')];
    await context.fnLoad(input);
    element('content').value = 'private';
    element('paidPost').checked = true;
    element('postPreview').value = '  preview  ';
    element('postPrice').value = '750';
    element('postPreview').reportValidity = element('postPrice').reportValidity = () => true;
    await context.fnSave();
    assert.equal(attempts.length, 0);
    element('payoutAccount').value = '91900123';
    context.confirm = message => {
        assert.match(message, /750원/);
        assert.match(message, /0123/);
        assert.match(message, /preview/);
        return false;
    };
    await context.fnSave();
    assert.equal(attempts.length, 0);
    context.confirm = () => true;
    await context.fnSave();
    await context.fnSave();
    assert.equal(attempts[0].get('preview'), 'preview');
    assert.equal(attempts[0].get('content'), 'private');
    assert.equal(attempts[0].get('payoutAccount'), '91900123');
    assert.equal(attempts[0].get('price'), '750');
    assert.equal(attempts[0].get('publishId'), attempts[1].get('publishId'));
    element('postPrice').value = '1250';
    await context.fnSave();
    assert.notEqual(attempts[1].get('publishId'), attempts[2].get('publishId'));
    element('paidPost').checked = false;
    await context.fnSave();
    for (const name of ['preview', 'price', 'payoutAccount']) assert.equal(attempts[3].has(name), false);
});

test('post photo editor keeps both selections, excludes individual files and preserves a failed upload', async () => {
    const revoked = [], updated = [];
    const {context, element, calls} = loadPage('board/editor.mjs', {
        removeEventListener() {},
        URL: {createObjectURL: file => 'blob:' + file.name, revokeObjectURL: value => revoked.push(value)},
    });
    const dialog = new Element();
    dialog.querySelector = element;
    dialog.showModal = () => { dialog.open = true; };
    dialog.close = () => { dialog.open = false; dialog.onclose(); };
    element('board-photo-picker').content = {firstElementChild: {cloneNode: () => dialog}};
    element('[data-pick]').focus = () => {};
    element('addPhotos').isConnected = true;
    context.createBoardEditor({afterUpdate: id => updated.push(id)}, context).addPhotos(13);
    const picker = element('input');
    for (const names of [['first.jpg', 'skip.jpg'], ['last.jpg']]) {
        picker.files = names.map(name => transientFile(name));
        await picker.onchange();
    }
    assert.equal(calls.length, 0);
    element('.board-photo-list').children[1].children[1].onclick();
    assert.deepEqual(revoked, ['blob:skip.jpg']);
    const send = context.fetch;
    context.fetch = async () => ({ok: false, json: async () => ({result: -1})});
    await element('[data-upload]').onclick();
    assert.equal(dialog.open, true);
    context.fetch = send;
    await element('[data-upload]').onclick();
    assert.equal(calls[0].url, '/api/boardImg/save?id=13');
    assert.deepEqual(calls[0].body.getAll('file').map(file => file.name), ['first.jpg', 'last.jpg']);
    assert.deepEqual(revoked, ['blob:skip.jpg', 'blob:first.jpg', 'blob:last.jpg']);
    assert.deepEqual(updated, [13]);
});

test('board writing requires a prepared photo before editing or publishing, including after reselecting', async () => {
    const page = loadPage('board/write.js');
    const input = page.element('upload');
    const content = page.element('content');
    const submit = page.element('submit');
    content.value = '복원된 초안';

    assert.equal(content.disabled, true);
    assert.equal(submit.disabled, true);
    await page.context.fnSave();
    assert.equal(page.calls.length, 0);

    const unreadable = transientFile('unreadable.jpg');
    unreadable.release();
    input.files = [unreadable];
    await page.context.fnLoad(input);
    assert.equal(content.disabled, true);
    assert.equal(submit.disabled, true);

    const gate = deferred();
    input.files = [transientFile('first.jpg', gate)];
    const loading = page.context.fnLoad(input);
    assert.equal(content.disabled, true);
    assert.equal(submit.disabled, true);
    gate.resolve();
    await loading;
    assert.equal(content.disabled, false);
    assert.equal(submit.disabled, false);

    page.context.fnPrevious();
    input.files = [];
    await page.context.fnLoad(input);
    assert.equal(content.value, '복원된 초안');
    assert.equal(content.disabled, true);
    assert.equal(submit.disabled, true);
    await page.context.fnSave();
    assert.equal(page.calls.length, 0);

    input.files = [transientFile('replacement.jpg')];
    await page.context.fnLoad(input);
    await page.context.fnSave();
    assert.deepEqual(page.calls.map(call => call.url), ['/api/board/write']);
    assert.equal(page.calls[0].body.get('content'), '복원된 초안');
    assert.equal(page.calls[0].body.get('file').name, 'replacement.jpg');
});

test('board video alone unlocks publishing without a JS copy and size limits precede file reads', async () => {
    const {context, element, calls, alerts} = loadPage('board/write.js');
    const picker = element('upload');
    const max = 100 * 1024 * 1024;
    const large = {name: 'large.jpg', size: max, arrayBuffer: assert.fail};
    const video = new File(['clip'], 'clip.MOV', {type: 'video/quicktime'});
    video.arrayBuffer = assert.fail;
    picker.files = [{...large, size: max + 1}];
    await context.fnLoad(picker);
    assert.match(alerts.pop(), /100MB/);
    assert.equal(element('content').disabled, true);
    assert.equal((await context.ImageUpload.boardFiles([large]))[0], large);
    await assert.rejects(context.ImageUpload.boardFiles(Array(11).fill(video)), /10개/);
    picker.files = [video];
    await context.fnLoad(picker);
    assert.equal(element('content').disabled, false);
    const player = element('imgDiv').children.find(node => node.controls);
    assert.equal(player.playsInline, true);
    assert.equal(player.src, 'blob:preview');
    await context.fnSave();
    assert.equal(calls[0].body.get('file').name, 'clip.MOV');
});

test('a failed replacement keeps the selected profile or collection photo available to upload', async () => {
    for (const path of ['member/detail.js', 'collection/save.js']) {
        const revoked = [];
        const page = loadPage(path, {URL: {
            createObjectURL: file => 'blob:' + file.name,
            revokeObjectURL: url => revoked.push(url),
        }});
        const input = page.element('upload');
        for (const name of ['first.jpg', 'second.jpg', 'unreadable.jpg']) {
            const file = transientFile(name);
            if (name === 'unreadable.jpg') file.release();
            input.files = [file];
            await page.context.fnLoad(input);
        }
        assert.deepEqual(revoked, ['blob:first.jpg']);
        assert.equal(page.alerts.length, 1);
        await page.context.fnSave();
        assert.equal(page.calls[0].body.get('file').name, 'second.jpg');
        if (path === 'collection/save.js') {
            assert.equal(JSON.parse(page.calls[1].body).imgSrc, '/test.jpg');
        }
    }
});

test('board preview releases each photo on navigation and ignores a late swipe after reset', async () => {
    const revoked = [];
    let swipe;
    const page = loadPage('board/write.js', {
        URL: {createObjectURL: file => 'blob:' + file.name, revokeObjectURL: url => revoked.push(url)},
        initImageSwipe: (image, actions) => { swipe = actions; },
    });
    const input = page.element('upload');
    input.files = [transientFile('a.jpg'), transientFile('b.jpg')];
    await page.context.fnLoad(input);
    const [left, image, right, counter] = page.element('imgDiv').children;
    right.onclick();
    assert.equal(image.src, 'blob:b.jpg');
    assert.equal(counter.innerText, '2 / 2');
    assert.equal(right.style.visibility, 'hidden');
    left.onclick();
    assert.equal(left.style.visibility, 'hidden');
    assert.equal(image.src, 'blob:a.jpg');
    page.context.fnPrevious();
    swipe.onNext();
    assert.deepEqual(revoked, ['blob:a.jpg', 'blob:b.jpg', 'blob:a.jpg']);
    assert.equal(image.src, 'blob:a.jpg');
});

const pageCases = [
    { script: 'board/write.js', endpoint: '/api/board/write', load: (p, input) => p.context.fnLoad(input), save: p => p.context.fnSave() },
    { script: 'member/detail.js', endpoint: '/api/member/detail/action', load: (p, input) => p.context.fnLoad(input), save: p => p.context.fnSave() },
    { script: 'collection/save.js', endpoint: '/api/collection/save/img', load: (p, input) => p.context.fnLoad(input), save: p => p.context.fnSave() },
    { script: 'diary/write.js', endpoint: '/api/diary/image/upload', input: 'imageInput', load: (p, input) => input.emit('change'), save: p => p.element('diaryForm').emit('submit') },
    { script: 'chat/chat.js', endpoint: '/api/chat/sendImage?roomId=room-1', load: (p, input) => p.context.fnLoad(input) },
];

for (const scenario of pageCases) {
    test(`${scenario.script}: no request during copying; retained bytes sent with explicit filename afterwards`, async () => {
        const page = loadPage(scenario.script);
        const input = page.element(scenario.input || 'upload');
        const gate = deferred();
        const source = transientFile('mobile.jpg', gate);
        input.files = [source];
        const selection = scenario.load(page, input);
        assert.equal(input.disabled, true);
        if (scenario.save) await scenario.save(page);
        input.files = [transientFile('other.jpg')];
        await scenario.load(page, input);
        assert.equal(page.calls.length, 0);
        gate.resolve();
        await selection;
        source.release();
        input.files = [];
        await scenario.load(page, input);
        if (scenario.save) await scenario.save(page);
        const call = page.calls.find(item => item.url.startsWith(scenario.endpoint));
        assert.ok(call, `expected upload request; alerts=${page.alerts.join(', ')}`);
        assert.equal(call.credentials, 'include');
        assert.equal(call.headers?.['Content-Type'], undefined);
        const files = call.body.getAll('file');
        assert.equal(files.length, 1);
        assert.equal(files[0].name, 'mobile.jpg');
        assert.deepEqual([...new Uint8Array(await files[0].arrayBuffer())], [255, 216, 217]);
        assert.equal(page.alerts.filter(message => /실패|없습니다/.test(message)).length, 0);
        assert.equal(input.disabled, false);
        if (scenario.script === 'chat/chat.js') {
            assert.deepEqual(page.messages[0], {id: 'test', type: 'IMAGE', roomId: 'room-1'});
        }
    });

}
