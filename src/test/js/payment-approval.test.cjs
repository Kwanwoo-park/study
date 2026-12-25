const {test} = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const {runInNewContext} = require('node:vm');
const source = readFileSync('src/main/resources/static/js/common/web-write.js', 'utf8');

function page(answer) {
    const origin = 'https://example.test';
    const writes = [];
    const window = {fetch: async (path, options) => {
        if (path === '/api/member/csrf') return Response.json({token: 'csrf'});
        writes.push({url: new URL(path, origin).href, ...options});
        return writes.length === 1 ? Response.json({code: 'PAYMENT_APPROVAL', message: '거래 내역'}, {status: 428})
            : Response.json({result: 10});
    }};
    const document = {
        baseURI: origin, body: {append() {}},
        createElement() {
            return {
                style: {}, setAttribute() {}, remove() {}, append(...children) {this.children = children;},
                close(value) { this.returnValue = value; this.onclose(); },
                showModal() {
                    const [form] = this.children;
                    const [, message, input, cancel] = form.children;
                    assert.equal(message.textContent, '거래 내역');
                    if (answer) {
                        input.value = answer;
                        form.onsubmit({preventDefault() {}});
                        assert.equal(input.value, '');
                    } else cancel.onclick();
                }
            };
        }
    };
    runInNewContext(source, {window, document, Request, Headers, Response, URL, location: {origin}});
    const send = () => window.fetch('/api/account/tran', {method: 'PATCH', body: '{"operationKey":"same"}',
        headers: {'X-XSRF-TOKEN': 'other-token', 'Content-Type': 'application/json'}});
    return {send, writes};
}

test('approval submits only the original same-origin transaction and preserves both CSRF headers', async () => {
    const {send, writes} = page('012345');
    assert.equal((await send()).status, 200);
    assert.equal(writes.length, 2);
    const [initial, approved] = writes;
    assert.equal(initial.url, approved.url);
    assert.equal(initial.body, approved.body);
    assert.equal(approved.method, 'PATCH');
    assert.equal(approved.redirect, 'error');
    assert.equal(initial.headers.has('X-Study-Payment-Code'), false);
    assert.equal(approved.headers.get('X-Study-Payment-Code'), '012345');
    assert.equal(approved.headers.get('X-Study-CSRF'), 'csrf');
    assert.equal(approved.headers.get('X-XSRF-TOKEN'), 'other-token');
});

test('cancelling approval stops the write', async () => {
    const {send, writes} = page(null);
    const response = await send();
    assert.equal(response.ok, false);
    assert.match((await response.json()).message, /취소/);
    assert.equal(writes.length, 1);
});
