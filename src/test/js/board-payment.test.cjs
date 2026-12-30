const {test} = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const {join} = require('node:path');
const vm = require('node:vm');
const source = ['core/client.js', 'core/ui.js', 'board/payment.js'].map(file =>
    readFileSync(join(__dirname, '../../main/resources/static/js', file), 'utf8')).join('\n');

class Field {
    constructor() { this.selectedIndex = 0; this.disabled = true; }
    addEventListener(name, handler) { this[name] = handler; }
    replaceChildren(...children) { this.children = children; }
    get value() { return this.children[this.selectedIndex].value; }
}

async function checkout(accounts, response = {ok: true, result: 10}) {
    const button = new Field(), select = new Field(), status = new Field();
    const requests = [];
    const elements = {
        boardCheckout: {dataset: {boardId: '42', price: '1250'}},
        purchaseButton: button, paymentAccount: select, paymentStatus: status,
    };
    const context = vm.createContext({
        document: {getElementById: id => elements[id], createElement: () => ({})},
        window: {location: {reload() { this.reloaded = true; }}},
        confirm: () => true,
        fetch: async (url, options) => {
            requests.push({url, ...options});
            if (options.method === 'POST') return {ok: response.ok, json: async () => response};
            return {ok: true, json: async () => ({accounts, token: 'fixture-token'})};
        },
    });
    vm.runInContext(source, context);
    await new Promise(resolve => setImmediate(resolve));
    return {button, select, status, context, requests};
}

const funded = {name: '생활비', account: '9191234567890', amount: 5000};

test('checkout requires a funded account, confirms the price and sends only one request', async () => {
    const {button, select, status, context, requests} = await checkout([{...funded, account: '123', amount: 250}, funded]);
    assert.equal(button.disabled, true);
    assert.match(status.children[0], /1,000원 부족/);
    assert.equal(status.children[1].href, '/account');
    select.selectedIndex = 1;
    select.change();
    assert.equal(button.disabled, false);
    assert.equal(status.textContent, '결제 후 잔액 3,750원');
    assert.doesNotMatch(select.children[1].textContent, /9191234567890/);
    context.confirm = () => false;
    await button.click();
    assert.equal(requests.length, 1);
    context.confirm = message => message.includes('1,250원');
    await Promise.all([button.click(), button.click()]);
    assert.equal(requests.length, 2);
    assert.equal(requests[1].url, '/api/board/purchase');
    assert.equal(requests[1].headers['X-XSRF-TOKEN'], 'fixture-token');
    assert.deepEqual(JSON.parse(requests[1].body), {boardId: 42, account: funded.account, expectedPrice: 1250});
    assert.equal(context.window.location.reloaded, true);
});

test('no account and failed checkout never unlock the post', async () => {
    const empty = await checkout([]);
    assert.equal(empty.button.disabled, true);
    assert.equal(empty.status.children[1].href, '/account');
    const error = await checkout([funded], {ok: false, message: '잔액이 부족합니다.'});
    await error.button.click();
    assert.equal(error.button.disabled, false);
    assert.equal(error.status.textContent, '잔액이 부족합니다.');
    assert.equal(error.context.window.location.reloaded, undefined);
});
