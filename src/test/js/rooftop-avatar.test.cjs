const {test} = require('node:test');
const assert = require('node:assert/strict');

const models = import('../../main/resources/static/js/playground/models.mjs');
const look = {skin: 1, hair: 2, hairColor: 0, top: 1, bottom: 3, shoes: 2};

test('RGB channels preserve leading zeros and reject invalid inputs', async () => {
    const {rgb, hex} = await import('../../main/resources/static/js/playground/color-editor.mjs');
    assert.equal(hex(rgb(0, 0, 0)), '#000000');
    assert.equal(hex(rgb(255, 255, 255)), '#ffffff');
    assert.equal(hex(rgb(0, 1, 255)), '#0001ff');
    for (const bad of [NaN, -1, 256, 0.5, undefined, '9']) {
        assert.equal(rgb(bad, 10, 10), null);
        assert.equal(rgb(10, bad, 10), null);
        assert.equal(rgb(10, 10, bad), null);
    }
});

function materials(avatar) {
    const result = [];
    avatar.root.traverse(mesh => { if (mesh.isMesh) result.push(mesh.material); });
    return result;
}

test('multiple accessories render once each and override legacy single selections', async () => {
    const {makeAvatar} = await models;
    function parts(selection) {
        const avatar = makeAvatar({...look, ...selection});
        const count = materials(avatar).length;
        avatar.dispose();
        return count;
    }
    const bare = parts({});
    assert.equal(parts({accessory: 3, accessories: []}), bare);
    const accessories = [1, 2, 3, 4, 5];
    let total = bare;
    for (const accessory of accessories) {
        const single = parts({accessory});
        assert.ok(single > bare);
        assert.equal(parts({accessories: [accessory]}), single);
        total += single - bare;
    }
    assert.equal(parts({accessories: [...accessories, 3]}), total);
});

test('recoloring the preview matches the saved avatar and leaves other players and shared materials alone', async () => {
    const {makeAvatar, outfitColor} = await models;
    const outfit = {...look, accessories: [2, 3]};
    const colors = {skin: 0xffd0cd, hairColor: 0, top: 0x0001ff, bottom: 0xffffff, shoes: 0x778899};
    const preview = makeAvatar(outfit);
    const saved = makeAvatar({...outfit, colors});
    const other = makeAvatar(outfit);
    const before = materials(preview);
    const palette = avatar => materials(avatar).map(m => m.color.getHex());
    const original = palette(preview);
    const replacements = new Map();
    for (const [part, color] of Object.entries(colors)) {
        const base = outfitColor(outfit, part);
        assert.ok(original.includes(base));
        replacements.set(base, color);
        preview.recolor(part, color);
    }
    const expected = original.map(color => replacements.get(color) ?? color);
    assert.deepEqual(palette(preview), expected);
    assert.deepEqual(palette(saved), expected);
    assert.deepEqual(palette(other), original);

    preview.recolor('top', 0);
    materials(preview).forEach((material, i) => assert.equal(material, before[i]));
    const disposed = new Set();
    for (const material of new Set(before)) material.addEventListener('dispose', () => disposed.add(material));
    preview.dispose();
    assert.equal(disposed.size, replacements.size);
    assert.ok(materials(other).every(material => !disposed.has(material)));
    saved.dispose();
    other.dispose();
});
