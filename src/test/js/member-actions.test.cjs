const {test} = require('node:test');
const assert = require('node:assert/strict');

test('withdrawal keeps self and admin destinations separate and ignores repeated clicks', async t => {
    const {bindWithdrawal} = await import('../../main/resources/static/js/member/account-actions.mjs');
    const requests = [];
    const messages = [];
    const button = {addEventListener(type, listener) { this[type] = listener; }};
    const click = () => button.click({preventDefault() {}});
    globalThis.window = {location: {href: '/admin/administrator'}};
    globalThis.alert = message => messages.push(message);
    globalThis.StudyClient = {async json(url, options) {
        requests.push([url, options.method]);
        return {result: 0};
    }};
    t.after(() => {
        delete globalThis.window;
        delete globalThis.alert;
        delete globalThis.StudyClient;
    });

    bindWithdrawal(button, {email: 'member+test@example.test'});
    await Promise.all([click(), click()]);
    assert.equal(window.location.href, '/admin/administrator');
    bindWithdrawal(button);
    await click();
    assert.deepEqual(requests, [
        ['/api/admin/member/withdrawal?email=member%2Btest%40example.test', 'DELETE'],
        ['/api/member/withdrawal', 'DELETE']
    ]);
    assert.equal(window.location.href, '/member/login');
    assert.deepEqual(messages, ['삭제되었습니다', '삭제되었습니다']);
});
