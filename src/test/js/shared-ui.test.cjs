const test = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const {join} = require('node:path');
const vm = require('node:vm');

function page(scripts, globals = {}) {
    const context = vm.createContext(globals);
    for (const script of scripts) {
        const path = join(__dirname, '../../main/resources/static/js', script);
        vm.runInContext(readFileSync(path, 'utf8'), context, {filename: script});
    }
    return context;
}

test('shared formatters escape text and preserve the two report detail formats', () => {
    const ctx = page(['common/format.js', 'report/format.js']);
    assert.equal(ctx.escapeHtml(null), '');
    assert.equal(ctx.escapeHtml(`<a title="'">&`), '&lt;a title=&quot;&#39;&quot;&gt;&amp;');
    assert.equal(ctx.shortDateTime(''), '-');
    assert.equal(ctx.localDateTime('unavailable'), 'unavailable');

    const format = vm.runInContext('ReportFormat', ctx);
    const report = {reason: 'SPAM', reasonDetail: '본문 반복'};
    assert.equal(format.reason(report), '스팸/도배');
    assert.equal(format.historyReason(report), '스팸/도배 - 본문 반복');
    assert.equal(format.reason({...report, reason: 'ETC'}), '기타: 본문 반복');
    assert.equal(format.status('NEW_STATUS'), 'NEW_STATUS');
    assert.equal(format.target('constructor'), 'constructor');
});

for (const prefix of ['', 'modal']) {
    test('editing content and visibility uses the visible board controls in ' + (prefix || 'detail'), async () => {
        const fields = {};
        const requests = [];
        const updated = [];
        const ctx = page(['board/editor.js'], {
            document: {getElementById: id => fields[id]},
            fetch: async (url, request) => {
                assert.equal(url, '/api/board/view');
                assert.equal(request.method, 'PATCH');
                requests.push(JSON.parse(request.body));
                return {ok: true, json: async () => ({result: 1})};
            }
        });
        const visibility = {checked: false, defaultChecked: true};
        fields[prefix ? 'modalEditVisibility' : 'editVisibility'] = visibility;
        fields[prefix ? 'modalContent' : 'content'] = {textContent: '저장된 본문'};
        fields[prefix ? 'modalEditContent' : 'editContent'] = {value: '수정한 본문'};
        const editor = ctx.createBoardEditor({prefix, afterUpdate: id => updated.push(id)});
        await editor.saveVisibility(5);
        editor.cancelVisibility();
        await editor.saveContent(5);
        assert.deepEqual(requests, [
            {id: 5, content: '저장된 본문', visibility: 'PRIVATE'},
            {id: 5, content: '수정한 본문', visibility: 'PUBLIC'}
        ]);
        assert.deepEqual(updated, [5, 5]);
    });
}

test('double tapping a liked photo leaves it liked and the heart toggles it once', async () => {
    const fields = {like7: {dataset: {reaction: '👏'}, setAttribute() {}}, like_cnt7: {textContent: '5'}};
    const calls = [];
    const ctx = page(['board/common-actions.js'], {
        document: {getElementById: id => fields[id]},
        Study: {notify: assert.fail, api: async (url, method) => {
            calls.push([url, method]);
            return calls.length === 1 ? {mine: null, counts: {'👏': 4}} : {mine: '❤️', counts: {'👏': 4, '❤️': 1}};
        }}
    });
    await ctx.fnOnlyLike(7);
    assert.deepEqual(calls, []);
    await ctx.fnLike(7);
    assert.equal(fields.like_cnt7.textContent, '4');
    await ctx.fnOnlyLike(7);
    assert.equal(fields.like_cnt7.textContent, '5');
    assert.deepEqual(calls, [['/reactions/board/7?emoji=', 'PUT'], ['/reactions/board/7?emoji=' + encodeURIComponent('❤️'), 'PUT']]);
});

test('switching a board reaction replaces the selected emoji without adding a second vote', async () => {
    const fields = {like7: {dataset: {}, setAttribute() {}}, like_cnt7: {}};
    const dialog = {open: true, close() { this.open = false; }};
    const row = {
        classList: {add() {}},
        replaceChildren(...items) { this.options = items; },
        querySelectorAll() { return this.options; }
    };
    const calls = [];
    const ctx = page(['board/common-actions.js', 'studio/social.js'], {
        window: {}, document: {getElementById: id => fields[id], querySelector: () => null},
        Study: {
            dialog: () => dialog, row: () => row, notify: assert.fail,
            button: (label, click) => ({label, click, setAttribute(name, value) { this[name] = value; }}),
            api: async (path, method = 'GET') => {
                calls.push([path, method]);
                return method === 'GET' ? {mine: '❤️', counts: {'❤️': 1, '👏': 2}} : {mine: '👏', counts: {'👏': 3}};
            }
        }
    });
    await ctx.window.studyReactions('board', 7, null, data => ctx.renderBoardReactions(7, data));
    assert.equal(row.options.length, 6);
    assert.equal(row.options.find(option => option['aria-pressed'] === 'true').label, '❤️ 1');
    assert.equal(fields.like_cnt7.textContent, '3');
    const saving = row.options.find(option => option.label === '👏 2').click();
    assert.equal(dialog.guard(), false);
    assert.ok(row.options.every(option => option.disabled));
    await saving;
    assert.equal(fields.like7.dataset.reaction, '👏');
    assert.equal(fields.like_cnt7.textContent, '3');
    assert.equal(dialog.open, false);
    assert.deepEqual(calls, [['/reactions/board/7', 'GET'], ['/reactions/board/7?emoji=' + encodeURIComponent('👏'), 'PUT']]);
});

test('a stopped ringtone cannot play when an earlier audio context resumes late', async () => {
    const resumes = [];
    const timers = new Set();
    let tones = 0;
    class AudioContext {
        resume() { return new Promise(resolve => resumes.push(resolve)); }
        async close() {}
        createOscillator() { tones++; }
    }
    const ctx = page(['common/ringtone.js'], {
        navigator: {},
        window: {
            AudioContext,
            setInterval(callback) { timers.add(callback); return callback; },
            clearInterval(callback) { timers.delete(callback); },
        },
    });
    const ringtone = ctx.createRingtone({frequency: 440, duration: 0.6, interval: 1800, volume: 0.12});
    ringtone.start();
    ringtone.start();
    assert.equal(timers.size, 1);
    resumes[0]();
    await Promise.resolve();
    assert.equal(tones, 0);
    ringtone.stop();
    resumes[1]();
    await Promise.resolve();
    assert.equal(tones, 0);
    assert.equal(timers.size, 0);
});

test('call alerts discard external links and share one preference lookup while loading', async () => {
    const requests = [];
    const read = [];
    const ctx = page(['common/read.js', 'common/ringtone.js', 'common/call-alerts.js'], {
        URL, navigator: {},
        window: {location: {origin: 'https://example.test'}, clearTimeout() {}, clearInterval() {}},
        document: {getElementById: () => null, body: {classList: {remove() {}}}},
        fetch: async url => {
            requests.push(url);
            return {ok: true, json: async () => ({enabled: false})};
        },
    });
    const alerts = ctx.createCallAlerts({markRead: id => read.push(id)});
    const url = '/chat/chatRoom?roomId=r&callId=c';
    await alerts.receive({id: 1, url: 'https://other.example.test' + url});
    assert.deepEqual(requests, []);
    await Promise.all([alerts.restore(), alerts.receive({id: 2, url})]);
    assert.deepEqual(requests, ['/api/chat/audio/preference']);
    assert.deepEqual(read, [2]);
});
