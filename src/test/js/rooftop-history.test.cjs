const {test} = require('node:test');
const assert = require('node:assert/strict');

function lines(from, to) {
    return Array.from({length: to - from + 1}, (_, i) => ({id: String(from + i)}));
}

async function viewer() {
    const {chatHistory} = await import('../../main/resources/static/js/playground/chat-history.mjs');
    const requests = [];
    const statuses = [];
    let top = 0;
    const list = {
        children: [], clientHeight: 180,
        get firstElementChild() { return this.children[0]; },
        get lastElementChild() { return this.children.at(-1); },
        get scrollHeight() { return this.children.reduce((size, row) => size + row.height, 0); },
        get scrollTop() { return top; },
        set scrollTop(value) { top = Math.max(0, Math.min(value, this.scrollHeight - this.clientHeight)); },
        replaceChildren() { this.children = []; top = 0; },
        insertBefore(row, next) { this.children.splice(next ? this.children.indexOf(next) : this.children.length, 0, row); },
        addEventListener(name, callback) { this.onScroll = callback; },
        getBoundingClientRect() { return {top: 0}; },
        scrollToRow(index) {
            this.scrollTop += this.children[index].getBoundingClientRect().top;
            this.onScroll();
        }
    };
    function makeRow(line, existing) {
        if (existing) {
            existing.mine = line.mine;
            return existing;
        }
        return {
            dataset: {}, height: Number(line.id) % 4 ? 28 : 84, mine: line.mine,
            get nextElementSibling() { return list.children[list.children.indexOf(this) + 1]; },
            getBoundingClientRect() {
                const previous = list.children.slice(0, list.children.indexOf(this));
                return {top: previous.reduce((size, row) => size + row.height, 0) - list.scrollTop};
            }
        };
    }
    const history = chatHistory(list, makeRow, before => { requests.push(before); return true; },
        (...status) => statuses.push(status));
    history.reset();
    return {list, history, requests, statuses};
}

test('loads each older page near its tenth remaining row and keeps the reading position', async () => {
    const {list, history, requests} = await viewer();
    history.page({lines: lines(126, 225), nextBefore: '126'});
    assert.equal(list.scrollTop, list.scrollHeight - list.clientHeight);
    list.scrollToRow(12);
    assert.deepEqual(requests, []);
    list.scrollToRow(10);
    list.scrollToRow(7);
    assert.deepEqual(requests, ['126']);
    const anchor = list.children[7];
    const before = anchor.getBoundingClientRect().top;
    history.live(lines(226, 226));
    history.page({lines: lines(26, 125), nextBefore: '26'});
    assert.equal(anchor.getBoundingClientRect().top, before);
    list.scrollToRow(9);
    history.page({lines: lines(1, 25), nextBefore: null});
    list.scrollToRow(0);
    assert.deepEqual(requests, ['126', '26']);
    assert.deepEqual(list.children.map(row => row.dataset.id), lines(1, 226).map(row => row.id));
});

test('merges an overlapping live batch with the first page, including the owner after rejoining', async () => {
    const {list, history} = await viewer();
    const base = 9007199254740992n;
    const ids = Array.from({length: 5}, (_, index) => String(base + BigInt(index)));
    history.live([{id: ids[1]}, {id: ids[4]}]);
    history.page({lines: ids.slice(0, 4).map(id => ({id, mine: true})), nextBefore: null});
    history.live([{id: ids[3]}, {id: ids[4]}]);
    assert.deepEqual(list.children.map(row => row.dataset.id), ids);
    assert.equal(list.children[1].mine, true);
});

test('a failed page can be retried with the same cursor and reconnect starts with a clean list', async () => {
    const {list, history, requests, statuses} = await viewer();
    history.failed('조회 실패');
    assert.deepEqual(statuses.at(-1), ['조회 실패', true]);
    history.load();
    history.load();
    assert.deepEqual(requests, [null]);
    history.page({lines: lines(26, 125), nextBefore: '26'});
    list.scrollToRow(2);
    history.failed('조회 실패');
    history.load();
    assert.deepEqual(requests, [null, '26', '26']);
    history.close();
    history.load();
    history.reset();
    history.page({lines: [], nextBefore: null});
    assert.deepEqual(requests, [null, '26', '26']);
    assert.deepEqual(statuses.at(-1), ['', false, true]);
    assert.equal(list.children.length, 0);
});
