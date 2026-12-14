const {test} = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const {join} = require('node:path');
const vm = require('node:vm');
const script = readFileSync(join(__dirname, '../../main/resources/static/js/report/bug-form.js'), 'utf8');

function openForm(fetch) {
    const element = (value = '') => ({
        value, focus() {}, addEventListener(type, handler) { this[type] = handler; },
    });
    const fields = {title: element(' 저장 실패 '), screen: element(' '), description: element(' 저장할 때 멈춰요 ')};
    const fieldset = element();
    const form = {
        ...element(), action: '/api/bug-reports', elements: fields,
        querySelector: selector => selector === 'fieldset' ? fieldset : element(),
        reset() { Object.values(fields).forEach(field => field.value = ''); },
    };
    const ids = {bugReportForm: form, bugCount: element(), bugError: element(), bugSuccess: element(), newReport: element()};
    vm.runInNewContext(script, {document: {getElementById: id => ids[id]}, fetch});
    return {...ids, fields, fieldset, send: () => form.submit({preventDefault() {}})};
}

test('a pending bug report is sent once and cleared only after confirmation', async () => {
    const requests = [];
    let resolve;
    const page = openForm((url, options) => {
        requests.push([url, options.method, JSON.parse(options.body)]);
        return new Promise(done => { resolve = done; });
    });
    const pending = page.send();
    await page.send();
    assert.equal(page.fieldset.disabled, true);
    assert.deepEqual(requests, [['/api/bug-reports', 'POST', {title: '저장 실패', screen: null, description: '저장할 때 멈춰요'}]]);
    resolve({status: 204});
    await pending;
    assert.equal(page.fields.description.value, '');
    assert.equal(page.bugReportForm.hidden, true);
    assert.equal(page.bugSuccess.hidden, false);
    page.newReport.click();
    assert.equal(page.bugReportForm.hidden, false);
    assert.equal(page.bugCount.textContent, '0 / 2,000');
});

test('blank fields never submit and a failed report can be retried without losing text', async () => {
    let attempts = 0;
    const page = openForm(async () => ++attempts === 1 ? {status: 429} : {status: 204});
    page.fields.title.value = '   ';
    await page.send();
    assert.equal(attempts, 0);
    page.fields.title.value = '오류';
    await page.send();
    assert.match(page.bugError.textContent, /잠시 후/);
    assert.equal(page.fieldset.disabled, false);
    assert.equal(page.fields.description.value, ' 저장할 때 멈춰요 ');
    await page.send();
    assert.equal(page.bugSuccess.hidden, false);
});
