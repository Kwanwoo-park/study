const {test} = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const {join} = require('node:path');
const vm = require('node:vm');

function element(tag) {
    return {
        tag, children: [], classList: {add() {}},
        append(...items) { this.children.push(...items); },
        replaceChildren(...items) { this.children = items; },
        addEventListener(event, listener) { this[event] = listener; },
        set innerHTML(_) { assert.fail('Report values must be rendered as text'); }
    };
}

function setup(page, fetch) {
    const nodes = new Map();
    const alerts = [];
    function getElementById(id) {
        if (!nodes.has(id)) nodes.set(id, element('div'));
        return nodes.get(id);
    }
    const window = element('window');
    const context = vm.createContext({document: {createElement: element, getElementById},
        window, fetch, URLSearchParams, alert: text => alerts.push(text)});
    for (const file of ['common/format', 'report/format', 'admin/report-list', 'admin/' + page]) {
        const code = readFileSync(join(__dirname, '../../main/resources/static/js', file + '.js'), 'utf8');
        vm.runInContext(code, context);
    }
    return {context, window, getElementById, alerts};
}

const response = data => ({ok: true, json: async () => data});
const report = {id: 7, targetType: 'BOARD', reason: 'ETC', reasonDetail: '기타 사유',
    description: '<b>설명</b>', snapshot: '<img src="photo.png">'};

test('a late history response cannot overwrite the selected filter or pagination', async () => {
    const requests = new Map();
    const app = setup('reportHistory', path => new Promise(resolve => requests.set(path, resolve)));
    const first = app.context.loadReportHistory();
    vm.runInContext("historyState.status = 'RESOLVED'", app.context);
    const second = app.context.loadReportHistory();

    requests.get('/api/admin/report/history?page=0&size=10&status=RESOLVED')(
        response({page: 0, totalPages: 2, list: [{...report, status: 'RESOLVED'}]}));
    await second;
    requests.get('/api/admin/report/history?page=0&size=10')(response({page: 0, totalPages: 4, list: []}));
    await first;

    const item = app.getElementById('report-history-list').children[0];
    assert.equal(item.children[0].children[1].textContent, '처리 완료');
    assert.equal(item.children[2].textContent, report.description);
    assert.equal(item.children[3].textContent, report.snapshot);
    assert.equal(app.getElementById('report-history-pagination').children.length, 2);
});

test('accepting a pending report updates it once and reloads the list', async () => {
    const paths = [];
    const app = setup('reportApply', async (path, options) => {
        paths.push(path);
        if (options.method === 'PATCH') {
            assert.deepEqual(JSON.parse(options.body), {status: 'REVIEWING', action: 'NONE', reportMemo: '신고 접수'});
            return response({result: 1});
        }
        return response({list: paths.length === 1 ? [report] : []});
    });
    await app.window.load();
    const list = app.getElementById('report-list');
    const button = list.children[0].children[0].children[1];
    const accepting = button.click();
    assert.equal(button.disabled, true);
    await accepting;

    assert.deepEqual(paths, ['/api/admin/report/pending', '/api/admin/report/7', '/api/admin/report/pending']);
    assert.equal(list.children[0].textContent, '접수 대기 중인 신고가 없습니다.');
    assert.equal(button.disabled, false);
});

test('a failed content deletion leaves the report open and allows another submission', async () => {
    const requests = [];
    const app = setup('reportProcess', async (path, options) => {
        requests.push([path, options.method, JSON.parse(options.body)]);
        return response({result: -1, message: '삭제할 수 없습니다.'});
    });
    app.context.confirm = () => true;
    const submit = {};
    await app.context.processReport({
        dataset: {reportId: '7', targetType: 'COMMENT', canDelete: 'true'},
        elements: {status: {value: 'RESOLVED'}, action: {value: 'CONTENT_DELETE'},
            reportMemo: {value: ''}, suspendedUntil: {value: ''}},
        querySelector: () => submit
    });
    assert.deepEqual(requests, [['/api/admin/report/7', 'PATCH', {status: 'RESOLVED', action: 'CONTENT_DELETE', reportMemo: '', suspendedUntil: null}]]);
    assert.deepEqual(app.alerts, ['삭제할 수 없습니다.']);
    assert.equal(submit.disabled, false);
});

test('word approval sends the selected risk through reports and rejection clears it', async () => {
    const requests = [];
    const app = setup('reportProcess', async (path, options) => {
        if (options.method === 'PATCH') requests.push([path, JSON.parse(options.body)]);
        else assert.equal(path, '/api/admin/report/reviewing');
        return response({result: 1, list: []});
    });
    const form = {
        dataset: {reportId: '14', targetType: 'FORBIDDEN_WORD', targetId: '예시'},
        elements: {status: {value: 'RESOLVED'}, risk: {value: 'MIDDLE'}, reportMemo: {value: ' 메모 '}},
        querySelector: () => ({})
    };
    await app.context.processReport(form);
    form.elements.status.value = 'REJECTED';
    await app.context.processReport(form);
    assert.deepEqual(requests, [
        ['/api/admin/report/14', {status: 'RESOLVED', action: 'REGISTER_WORD', risk: 'MIDDLE', reportMemo: '메모'}],
        ['/api/admin/report/14', {status: 'REJECTED', action: 'NONE', reportMemo: '메모'}]
    ]);
    assert.deepEqual(app.alerts, []);
});

test('temporary suspension keeps the chosen Korean hour and minute', () => {
    const {context} = setup('reportProcess', assert.fail);
    const form = {
        dataset: {targetType: 'MEMBER'},
        elements: {status: {value: 'RESOLVED'}, action: {value: 'TEMPORARY_SUSPEND'},
            reportMemo: {value: ''}, suspendedUntil: {value: '2030-12-01T11:42'}}
    };
    assert.equal(context.reportDecision(form).suspendedUntil, '2030-12-01T11:42:00');
    form.elements.action.value = 'NONE';
    assert.equal(context.reportDecision(form).suspendedUntil, null);
});

test('word review removes sanction controls and requires a risk only for approval', () => {
    const {context} = setup('reportProcess', assert.fail);
    const removed = [];
    const option = {};
    const status = {...element('select'), value: 'RESOLVED', querySelector: () => option};
    const risk = {};
    const riskField = {hidden: true};
    context.configureDecision({
        dataset: {targetType: 'FORBIDDEN_WORD'},
        elements: {status, risk},
        querySelector: key => key === '.word-risk-field' ? riskField : {remove: () => removed.push(key)}
    });
    assert.deepEqual(removed, ['.report-action-field', '.temporary-suspend-field']);
    assert.equal(option.textContent, '승인 및 등록');
    assert.equal(risk.required, true);
    assert.equal(riskField.hidden, false);
    status.value = 'REJECTED';
    status.change();
    assert.equal(risk.required, false);
    assert.equal(riskField.hidden, true);
});
