const {test} = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const {join} = require('node:path');
const vm = require('node:vm');

const script = readFileSync(join(__dirname, '../../main/resources/static/js/board/daily-quote.js'), 'utf8');

function openFeed(fetch) {
    const fields = {};
    const card = {
        dataset: {nextChange: '1000'},
        querySelector(name) { return fields[name] ??= {}; }
    };
    const document = {
        querySelector: () => card,
        addEventListener(type, handler) { this[type] = handler; }
    };
    const clock = {now: 0};
    vm.runInNewContext(script, {
        fetch, document, window: document, Date: {now: () => clock.now},
        setTimeout(handler, delay) { clock.handler = handler; clock.delay = delay; return 1; },
        clearTimeout() { clock.handler = undefined; }
    });
    return {card, clock, document, fields};
}

test('the rendered quote needs no request until midnight, including on history restore', async () => {
    let requests = 0;
    const feed = openFeed(async path => {
        assert.equal(path, '/api/mobile/daily-quote');
        requests++;
        return {ok: true, status: 200, json: async () => ({
            date: '2026-12-15', text: '새 문장', author: '글쓴이', source: '작품',
            url: 'https://example.test/book', paraphrased: false, nextChangeAt: 86401000
        })};
    });
    const {document, fields, clock} = feed;
    await document.pageshow();
    assert.equal(clock.delay, 1000);
    assert.equal(requests, 0);
    clock.now = 1000;
    document.hidden = true;
    await clock.handler();
    assert.equal(requests, 0);
    document.hidden = false;
    await Promise.all([document.visibilitychange(), document.pageshow()]);
    assert.equal(requests, 1);
    assert.equal(fields.blockquote.textContent, '새 문장');
    assert.equal(fields.time.dateTime, '2026-12-15');
    assert.equal(fields['.quote-author'].textContent, '글쓴이');
    assert.equal(fields['.quote-source'].href, 'https://example.test/book');
    assert.equal(fields['.quote-credit'].hidden, false);
    assert.equal(fields['.quote-kind'].hidden, true);
    assert.equal(clock.delay, 86400000);
});

test('a failure hides only the expired card and expired sessions stop retrying', async () => {
    const statuses = [503, 401];
    const {card, clock, document} = openFeed(async () => ({ok: false, status: statuses.shift()}));
    clock.now = 1000;
    await clock.handler();
    assert.equal(card.hidden, true);
    assert.equal(clock.delay, 300000);
    clock.now += clock.delay;
    await clock.handler();
    await document.pageshow();
    assert.equal(clock.handler, undefined);
});
