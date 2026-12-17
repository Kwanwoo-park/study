const {test} = require('node:test');
const assert = require('node:assert/strict');

test('the avatar model renders every selected accessory exactly once, including legacy outfits', async () => {
    const {makeAvatar} = await import('../../main/resources/static/js/playground/models.mjs');
    const clothing = {skin: 1, hair: 0, hairColor: 0, top: 0, bottom: 0, shoes: 0};
    function parts(selection) {
        const meshes = [];
        makeAvatar({...clothing, ...selection}).root.traverse(mesh => {
            if (mesh.isMesh) meshes.push([mesh.geometry.type, mesh.material.color.getHex(), ...mesh.position.toArray()].join('/'));
        });
        return meshes.sort();
    }
    const bare = parts({accessory: 0});
    const extras = new Map();
    for (const id of [1, 2, 3, 4, 5]) {
        const single = parts({accessory: id});
        extras.set(id, single.filter(mesh => !bare.includes(mesh)));
        assert.ok(extras.get(id).length > 0);
        assert.deepEqual(parts({accessories: [id]}), single);
    }
    for (const ids of [[], [1, 2], [1, 3], [2, 3], [1, 2, 3], [1, 2, 3, 4, 5], [3, 1, 3]]) {
        const added = [...new Set(ids)].flatMap(id => extras.get(id));
        assert.deepEqual(parts({accessory: 3, accessories: ids}), [...bare, ...added].sort());
    }
});
