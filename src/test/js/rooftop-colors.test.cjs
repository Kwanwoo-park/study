const {test} = require('node:test');
const assert = require('node:assert/strict');

const look = {skin: 1, hair: 2, hairColor: 0, top: 1, bottom: 3, shoes: 2, accessories: [2, 3]};

test('RGB channels preserve black, white and leading zeros, rejecting unfinished or invalid inputs', async () => {
    const {rgb, hex} = await import('../../main/resources/static/js/playground/color-editor.mjs');
    assert.equal(hex(rgb(0, 0, 0)), '#000000');
    assert.equal(hex(rgb(255, 255, 255)), '#ffffff');
    assert.equal(hex(rgb(0, 1, 255)), '#0001ff');
    assert.equal(hex(rgb(192, 12, 6)), '#c00c06');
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

test('the preview and a newly loaded avatar color the same parts without tinting other players or accessories', async () => {
    const {makeAvatar, outfitColor} = await import('../../main/resources/static/js/playground/models.mjs');
    const colors = {skin: 0xffd0cd, hairColor: 0, top: 0x0001ff, bottom: 0xffffff, shoes: 0x778899};
    const preview = makeAvatar(look);
    const saved = makeAvatar({...look, colors});
    const other = makeAvatar(look);
    const before = materials(preview);
    const original = before.map(m => m.color.getHex());
    const palettes = new Map();
    for (const [part, color] of Object.entries(colors)) {
        const base = outfitColor(look, part);
        assert.ok(original.includes(base));
        assert.equal(outfitColor({...look, colors}, part), color);
        palettes.set(base, color);
        preview.recolor(part, color);
    }
    const expected = original.map(color => palettes.get(color) ?? color);
    assert.deepEqual(materials(preview).map(m => m.color.getHex()), expected);
    assert.deepEqual(materials(saved).map(m => m.color.getHex()), expected);
    assert.deepEqual(materials(other).map(m => m.color.getHex()), original);
    for (let i = 0; i < 256; i++) preview.recolor('top', i);
    materials(preview).forEach((material, i) => assert.equal(material, before[i]));
    const disposed = new Set();
    for (const material of new Set(before)) material.addEventListener('dispose', () => disposed.add(material));
    preview.dispose();
    assert.equal(disposed.size, 5);
    assert.ok(materials(other).every(material => !disposed.has(material)));
    saved.dispose();
    other.dispose();
});
