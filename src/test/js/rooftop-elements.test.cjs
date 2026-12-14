const {test} = require('node:test');
const assert = require('node:assert/strict');
const elements = import('../../main/resources/static/js/playground/battle-elements.mjs');

test('the rooftop chart draws an arrow for each advantage, following the live skill catalog', async () => {
    const {chartLinks} = await import('../../main/resources/static/js/playground/battle-chart.mjs');
    const strong = {
        WATER: ['FIRE', 'EARTH'], FIRE: ['AIR', 'GRASS'], EARTH: ['ELECTRIC', 'FIRE'],
        AIR: ['EARTH', 'GRASS'], ELECTRIC: ['WATER', 'AIR'], GRASS: ['WATER', 'ELECTRIC']
    };
    const catalog = {};
    for (const from of Object.keys(strong)) {
        const vs = {};
        for (const to of Object.keys(strong)) {
            vs[to] = {percent: strong[from].includes(to) ? 120 : strong[to].includes(from) ? 80 : 100};
        }
        catalog[from] = {vs};
    }
    const links = chartLinks(catalog);
    assert.equal(links.length, 12);
    for (const [from, rivals] of Object.entries(strong)) {
        assert.deepEqual(links.filter(link => link.from === from).map(link => link.to).sort(), rivals.sort());
    }
    for (const {line, tip} of links) assert.doesNotMatch(line + tip, /NaN|Infinity/);
    catalog.FIRE.vs.GRASS.percent = 80;
    catalog.GRASS.vs.FIRE.percent = 120;
    const changed = chartLinks(catalog);
    assert.ok(changed.some(link => link.from === 'GRASS' && link.to === 'FIRE'));
    assert.ok(!changed.some(link => link.from === 'FIRE' && link.to === 'GRASS'));
});

test('all six rooftop signatures display the damage supplied for the current opponent', async () => {
    const {names, skillText} = await elements;
    const power = {damage: 17, boosted: 29};
    const moves = ['TIDE', 'FLAME', 'QUAKE', 'GUST', 'VOLT', 'ROOT'];
    assert.equal(new Set(moves.map(move => names[move])).size, 6);
    for (const move of moves) {
        assert.ok(names[move]);
        assert.match(skillText(move, power), /17/);
    }
    assert.match(skillText('QUAKE', power), /관통 29/);
    assert.match(skillText('GUST', power), /별을 쓰면 29/);
    assert.match(skillText('FLAME', power), /3턴/);
});

test('the element badge reveals the practice opponent only after the match begins', async () => {
    const {elementTag} = await elements;
    const tag = {dataset: {}};
    elementTag(tag, undefined);
    assert.equal(tag.textContent, '랜덤');
    for (const [element, label] of Object.entries({
        WATER: '물', FIRE: '불', EARTH: '흙', AIR: '공기', ELECTRIC: '전기', GRASS: '풀'
    })) {
        elementTag(tag, element);
        assert.equal(tag.dataset.element, element);
        assert.equal(tag.textContent, label);
    }
});
