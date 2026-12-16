const {test} = require('node:test');
const assert = require('node:assert/strict');

test('only an online rival can be challenged again and practice is separate', async t => {
    const {growthLog} = await import('../../main/resources/static/js/playground/growth.mjs');
    const nodes = new Map();
    function element() {
        return {
            children: [],
            append(...values) { this.children.push(...values); },
            replaceChildren(...values) { this.children = values; },
            setAttribute(name, value) { this[name] = value; },
            addEventListener(name, action) { this[name] = action; },
            showModal() { this.open = true; },
            close() { this.open = false; }
        };
    }
    const byId = id => {
        if (!nodes.has(id)) nodes.set(id, element());
        return nodes.get(id);
    };
    const tabs = ['battles', 'practice', 'weekly'].map(list => ({...element(), dataset: {list}}));
    byId('growth').querySelectorAll = () => tabs;
    global.document = {getElementById: byId, createElement: element};
    t.after(() => delete global.document);
    const sent = [];
    const view = growthLog((type, data) => sent.push({type, data}));
    const entry = {rival: '친구', date: '2026-12-16', result: 'win', turns: 2, xp: 20, element: 'FIRE', against: 'WATER'};
    view.receive({
        xp: 55, level: 2, daily: true, mastery: [], weekly: [{name: '친구', wins: 2}],
        battles: [entry, {...entry, online: 'public-id'}], practice: []
    });
    byId('growth-open').click();
    const list = byId('growth-list');
    assert.equal(list.children[0].children.length, 1);
    assert.match(byId('growth-reward').textContent, /빛 고리 획득/);
    list.children[1].children[1].onclick();
    assert.deepEqual(sent.at(-1), {type: 'battle', data: {action: 'challenge', to: 'public-id'}});
    assert.equal(byId('growth').open, false);
    tabs[1].click();
    assert.match(list.children[0].textContent, /기록이 없어요/);
    tabs[2].click();
    assert.equal(list.children[0].children[1].textContent, '2승');
});
