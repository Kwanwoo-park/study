const {test} = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const {join} = require('node:path');
const vm = require('node:vm');
const script = readFileSync(join(__dirname, '../../main/resources/static/js/common/page-back.js'), 'utf8');

const home = 'https://www.kwanwoo.site/board/main';
const post = 'https://www.kwanwoo.site/board/view?id=1';

function clickBack({referrer = home, length = 2, backThrows = false} = {}) {
    let click, backCalls = 0;
    const window = {
        location: {href: post},
        history: {length, back() {
            backCalls++;
            if (backThrows) throw new Error('Unavailable');
        }},
    };
    const document = {referrer, addEventListener(name, handler) { if (name === 'click') click = handler; }};
    vm.runInNewContext(script, {URL, window, document});
    const event = {
        button: 0, target: {closest: () => ({href: home})},
        preventDefault() { this.defaultPrevented = true; }
    };
    click(event);
    assert.ok(event.defaultPrevented);
    return {backCalls, href: window.location.href};
}

test('back uses same-site history, with the page fallback for missing or unusable entries', () => {
    assert.deepEqual(clickBack(), {backCalls: 1, href: post});
    for (const options of [{length: 1}, {referrer: ''}, {referrer: post}, {referrer: 'https://elsewhere.test/'}]) {
        assert.deepEqual(clickBack(options), {backCalls: 0, href: home});
    }
    assert.deepEqual(clickBack({backThrows: true}), {backCalls: 1, href: home});
});
