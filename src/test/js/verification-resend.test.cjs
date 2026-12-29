const {test} = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const {runInNewContext} = require('node:vm');

test('resend uses the server delay and recovers after a delayed timer tick', () => {
    let tick, submit, now = 0;
    const button = {
        textContent: '인증번호 다시 받기', dataset: {resendSeconds: '17'},
        form: {addEventListener(_, listener) { submit = listener; }}
    };
    const window = {addEventListener() {}};
    runInNewContext(readFileSync('src/main/resources/static/js/member/resend.js', 'utf8'), {
        document: {getElementById: () => button}, window,
        Date: {now: () => now}, setTimeout(callback) { tick = callback; }
    });
    assert.equal(button.disabled, true);
    assert.match(button.textContent, /17초/);
    let prevented = false;
    submit({preventDefault() { prevented = true; }});
    assert.equal(prevented, true);
    now = 20_000;
    tick();
    assert.equal(button.disabled, false);
    assert.equal(button.textContent, '인증번호 다시 받기');
    window.verificationResend(button, 0);
    assert.equal(button.disabled, false);
});
