const {test} = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const {runInNewContext} = require('node:vm');

test('resend uses the server delay and recovers after a delayed timer tick', () => {
    let tick, submit, pageShow, now = 0;
    const button = {
        textContent: '인증번호 다시 받기', dataset: {resendSeconds: '17'},
        form: {addEventListener(_, listener) { submit = listener; }}
    };
    const window = {addEventListener(_, listener) { pageShow = listener; }};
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
    submit({preventDefault: () => assert.fail('should submit after cooldown')});
    assert.equal(button.disabled, true);
    pageShow({persisted: true});
    assert.equal(button.disabled, false);
});

test('both password flows honor Retry-After and only a valid recovery proof can be reused', async () => {
    const stored = new Map();
    let now = 0;
    const context = {
        document: {getElementById: () => null}, window: {}, Date: {now: () => now}, setTimeout() {},
        sessionStorage: {
            setItem: (key, value) => stored.set(key, value),
            getItem: key => stored.get(key), removeItem: key => stored.delete(key)
        },
        fetch: async () => ({
            ok: false, status: 429, headers: {get: () => '22'}, json: async () => ({message: '대기'})
        })
    };
    for (const file of ['core/client', 'member/resend']) {
        runInNewContext(readFileSync('src/main/resources/static/js/' + file + '.js', 'utf8'), context);
    }
    const verification = context.window.MemberVerification;
    const email = 'member@example.test';
    for (const send of [verification.sendChange, verification.sendRecovery]) {
        const button = {textContent: '발송'};
        await assert.rejects(send(button, email), /대기/);
        assert.equal(button.disabled, true);
        assert.match(button.textContent, /22초/);
    }
    context.fetch = async () => ({ok: true, json: async () => ({status: 'ok'})});
    await assert.rejects(verification.verifyRecovery(email, '123456'), /인증/);
    assert.equal(stored.size, 0);
    context.fetch = async () => ({ok: true, json: async () => ({status: 'ok', verificationToken: 'proof'})});
    await verification.verifyRecovery(email, '123456');
    assert.equal(verification.recoveryToken(email), 'proof');
    assert.equal(verification.recoveryToken('another@example.test'), undefined);
    now = 300_000;
    assert.equal(verification.recoveryToken(email), undefined);
});
