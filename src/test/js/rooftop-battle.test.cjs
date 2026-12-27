const {test} = require('node:test');
const assert = require('node:assert/strict');
const elements = import('../../main/resources/static/js/playground/battle-elements.mjs');

test('the chart follows changes in the live skill catalog and omits neutral matchups', async () => {
    const {chartLinks} = await import('../../main/resources/static/js/playground/battle-chart.mjs');
    const types = ['WATER', 'FIRE', 'EARTH', 'AIR', 'ELECTRIC', 'GRASS'];
    const catalog = {};
    for (const type of types) {
        catalog[type] = {vs: Object.fromEntries(types.map(rival => [rival, {percent: 100}]))};
    }
    const links = () => new Set(chartLinks(catalog).map(link => [link.from, link.to]));
    catalog.WATER.vs.FIRE.percent = 120;
    catalog.FIRE.vs.GRASS.percent = 120;
    catalog.GRASS.vs.FIRE.percent = 80;
    assert.deepEqual(links(), new Set([['WATER', 'FIRE'], ['FIRE', 'GRASS']]));
    catalog.FIRE.vs.GRASS.percent = 80;
    catalog.GRASS.vs.FIRE.percent = 120;
    assert.deepEqual(links(), new Set([['WATER', 'FIRE'], ['GRASS', 'FIRE']]));
});

test('signature moves report damage and conditional boosts for the current opponent', async () => {
    const {skillText} = await elements;
    const power = {damage: 17, boosted: 29};
    for (const move of ['TIDE', 'FLAME', 'QUAKE', 'GUST', 'VOLT', 'ROOT']) {
        assert.match(skillText(move, power), /17/);
    }
    assert.match(skillText('QUAKE', power), /29/);
    assert.match(skillText('GUST', power), /29/);
});

test('the element badge hides the previous opponent when a new practice match is pending', async () => {
    const {elementTag} = await elements;
    const tag = {dataset: {}};
    elementTag(tag, 'WATER');
    assert.equal(tag.dataset.element, 'WATER');
    const known = tag.textContent;
    elementTag(tag, undefined);
    assert.equal(tag.dataset.element, '');
    assert.notEqual(tag.textContent, known);
});

test('only an online rival can be challenged again and practice has a separate history', async t => {
    const {growthLog} = await import('../../main/resources/static/js/playground/growth.mjs');
    function element() {
        return {
            children: [],
            append(...items) { this.children.push(...items); },
            replaceChildren(...items) { this.children = items; },
            setAttribute() {},
            addEventListener(name, action) { this[name] = action; },
            showModal() { this.open = true; },
            close() { this.open = false; }
        };
    }
    const nodes = {};
    const byId = id => nodes[id] ??= element();
    const tabs = ['battles', 'practice', 'weekly'].map(list => ({...element(), dataset: {list}}));
    byId('growth').querySelectorAll = () => tabs;
    global.document = {getElementById: byId, createElement: element};
    t.after(() => delete global.document);

    const sent = [];
    const view = growthLog((type, data) => sent.push({type, data}));
    byId('growth-open').click();
    const entry = {rival: '친구', result: 'win', element: 'FIRE', against: 'WATER'};
    view.receive({
        xp: 55, level: 2, mastery: [], weekly: [{name: '친구', wins: 2}],
        battles: [entry, {...entry, online: 'public-id'}], practice: []
    });
    const list = byId('growth-list');
    const challenges = () => list.children.flatMap(row => row.children).filter(item => item.onclick);
    assert.equal(challenges().length, 1);
    challenges()[0].onclick();
    assert.deepEqual(sent.at(-1), {type: 'battle', data: {action: 'challenge', to: 'public-id'}});
    assert.equal(byId('growth').open, false);
    tabs[1].click();
    assert.equal(challenges().length, 0);
    tabs[2].click();
    assert.match(list.children[0].children[1].textContent, /2/);
});
