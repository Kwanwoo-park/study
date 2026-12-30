const {test} = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const {join} = require('node:path');
const vm = require('node:vm');
const {mountReport} = require('../../main/resources/static/js/report/form.mjs');

function reportForm(type, status = 200, source) {
    const requests = [];
    const nodes = {};
    function getElementById(id) {
        if (id === 'word' && type !== 'FORBIDDEN_WORD') return null;
        if (id === 'targetIdDisplay' && type === 'FORBIDDEN_WORD') return null;
        return nodes[id] ??= {
            value: '', dataset: {}, classList: {add() {}, remove() {}, toggle() {}},
            focus() { this.focused = true; },
            addEventListener(event, handler) { this[event] = handler; }
        };
    }
    getElementById('targetTypeDisplay').dataset.value = type;
    if (type !== 'FORBIDDEN_WORD') getElementById('targetIdDisplay').dataset.value = '42';
    const location = {origin: 'https://example.test', search: source ? '?roomId=team' : '?returnUrl=/board/main'};
    const context = vm.createContext({
        location, history: {length: 1}, document: {getElementById},
        async fetch(path, options) {
            if (source && path === '/api/chat/message/42/reference?roomId=team') return Response.json({message: source});
            requests.push({path, method: options.method, body: JSON.parse(options.body)});
            return {ok: status === 200, status, json: async () => ({result: status === 200 ? 7 : -1})};
        }
    });
    for (const script of ['core/client', 'report/format']) {
        vm.runInContext(readFileSync(join(__dirname, '../../main/resources/static/js', script + '.js'), 'utf8'), context);
    }
    mountReport(context, vm.runInContext('ReportFormat', context));
    nodes.reason.value = 'ABUSE';
    nodes.description.value = ' 신청 이유 ';
    async function submit() {
        await nodes.reportForm.submit({preventDefault() {}});
    }
    return {requests, nodes, location, submit};
}

test('a word is required, trimmed and sent through the regular report endpoint', async () => {
    const {requests, nodes, location, submit} = reportForm('FORBIDDEN_WORD');
    assert.equal(nodes.targetTypeDisplay.textContent, '금칙어 신청');
    nodes.word.value = '  ';
    await submit();
    assert.equal(requests.length, 0);
    assert.match(nodes.reportMessage.textContent, /단어/);
    nodes.word.value = '  신청단어  ';
    await submit();
    assert.deepEqual(requests, [{path: '/api/report', method: 'POST', body: {
        targetType: 'FORBIDDEN_WORD', targetId: '신청단어', reason: 'ABUSE',
        reasonDetail: '', description: '신청 이유', snapshot: ''
    }}]);
    assert.equal(location.href, '/report/my');
});

test('a duplicate word keeps the form open with the existing input', async () => {
    const {nodes, location, submit} = reportForm('FORBIDDEN_WORD', 409);
    nodes.word.value = '중복단어';
    await submit();
    assert.equal(location.href, undefined);
    assert.equal(nodes.word.value, '중복단어');
    assert.equal(nodes.word.focused, true);
    assert.equal(nodes.submitButton.disabled, false);
    assert.match(nodes.reportMessage.textContent, /이미/);
});

test('ordinary reports keep the source identifier and return to the original page', async () => {
    const {requests, location, submit} = reportForm('BOARD');
    await submit();
    assert.equal(requests[0].body.targetId, '42');
    assert.equal(location.href, '/board/main');
});

test('only the active chat message prefills a snapshot and edits take priority', async () => {
    const source = {id: '42', status: 'ACTIVE', message: '대화 내용'};
    const report = reportForm('CHAT_MESSAGE', 200, source);
    const deleted = reportForm('CHAT_MESSAGE', 200, {...source, status: 'DELETED_FOR_ALL'});
    const cleared = reportForm('CHAT_MESSAGE', 200, source);
    cleared.nodes.snapshot.input();
    await new Promise(setImmediate);
    assert.equal(report.nodes.snapshot.value, '대화 내용');
    assert.equal(deleted.nodes.snapshot.value, '');
    assert.equal(cleared.nodes.snapshot.value, '');
    report.nodes.snapshot.value = '직접 입력';
    await report.submit();
    assert.equal(report.requests[0].body.snapshot, '직접 입력');
});

test('concurrent submits send one report and restore the button after the response', async () => {
    const {requests, submit, nodes} = reportForm('BOARD');
    const first = submit();
    assert.equal(nodes.submitButton.disabled, true);
    await submit();
    await first;
    assert.equal(requests.length, 1);
    assert.equal(nodes.submitButton.disabled, false);
});
