const {test} = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const vm = require('node:vm');

test('filtering and clearing the chat directory leave archived rooms hidden', () => {
    const filter = new EventTarget();
    const window = new EventTarget();
    const rows = ['하늘', '여름 Team', '여름'].map((textContent, index) => {
        const row = {
            hidden: index === 2,
            querySelector: () => ({textContent}),
            classList: {toggle(name, value) { row.filtered = value; }}
        };
        return row;
    });
    const document = {
        getElementById: () => filter,
        querySelectorAll: () => rows,
        querySelector: () => ({})
    };
    vm.runInNewContext(readFileSync('src/main/resources/static/js/chat/list.js', 'utf8'), {window, document});

    filter.value = ' team ';
    window.dispatchEvent(new Event('pageshow'));
    assert.deepEqual(rows.map(row => row.filtered), [true, false, true]);
    filter.value = '여름';
    filter.dispatchEvent(new Event('input'));
    assert.deepEqual(rows.map(row => row.filtered), [true, false, false]);
    assert.equal(rows[2].hidden, true);
    filter.value = '';
    filter.dispatchEvent(new Event('input'));
    assert.deepEqual(rows.map(row => row.filtered), [false, false, false]);
    assert.equal(rows[2].hidden, true);
});
