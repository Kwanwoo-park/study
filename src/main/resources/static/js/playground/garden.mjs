import * as THREE from '../../lib/three-r180/three.module.min.js';
import {shapes} from './models.mjs?v=20261211-accessories';

const paint = [0xe99472, 0x65a994, 0x91a9d6, 0xc1a0ca];

export function buildGarden(scene, map) {
    const batches = new Map();
    const transform = new THREE.Object3D();
    const up = new THREE.Vector3(0, 1, 0);
    // Group the static scenery by geometry so the garden takes only a few draw calls on phones.
    function add(shape, color, x, y, z, w, h, d, tilt = 0, yaw = 0) {
        transform.position.set(x, y, z);
        transform.scale.set(w, h, d);
        transform.rotation.set(0, yaw, tilt);
        store(shape, color);
    }
    function store(shape, color) {
        transform.updateMatrix();
        if (!batches.has(shape)) batches.set(shape, []);
        batches.get(shape).push([transform.matrix.clone(), color]);
    }
    function rod(color, a, b, thickness) {
        const direction = b.clone().sub(a);
        transform.position.copy(a).lerp(b, .5);
        transform.scale.set(thickness, direction.length(), thickness);
        transform.quaternion.setFromUnitVectors(up, direction.normalize());
        store('cylinder', color);
    }
    const box = (...args) => add('box', ...args);
    const v = (x, y, z) => new THREE.Vector3(x, y, z);
    const w = map.halfWidth + .75, d = map.halfDepth + .75;
    box(0xb57965, 0, -1.65, 0, w * 2, 3.2, d * 2);
    box(0xf0cfaa, 0, -.18, 0, w * 2 + .3, .36, d * 2 + .3);
    for (let x = -10; x <= 10; x++) {
        for (let z = -6; z <= 6; z++) {
            const tint = [0xe4c4a0, 0xe7c9a9, 0xeacfb0, 0xe5c8a7][Math.abs(x * 19 + z * 7) % 4];
            box(tint, x, -.007, z, .99, .042, .99);
        }
        if (x % 2 === 0) {
            box(0x996b62, x, -1.6, d + .008, 1.32, 1.28, .04);
            box(0x759395, x, -1.54, d + .04, 1.07, 1.02, .05);
            box(0xe9bfa0, x, -1.54, d + .08, .07, 1.07, .06);
        }
    }
    for (const side of [-1, 1]) {
        box(0xf2d3ab, side * w, .32, 0, .32, .76, d * 2);
        box(0xb99076, side * w, .72, 0, .42, .09, d * 2);
    }
    box(0xf1d3ac, 0, .45, -d, w * 2, .92, .35);
    box(0x9d8c78, 0, .93, -d, w * 2, .11, .44);
    box(0xefd0a5, 0, .13, d, w * 2, .27, .26);
    for (let x = -10; x <= 10; x += 2) box(0x657e78, x, 1.25, -d, .06, .68, .06);
    box(0x879e87, 0, 1.55, -d, 20.2, .06, .07);

    const {x: ex, z: ez} = map.lift;
    box(0x9bafa2, ex, 1.5, ez, 3.9, 3, 2.45);
    box(0xf5d6a2, ex, 3.07, ez, 4.15, .2, 2.68);
    box(0x5e7876, ex, 1.32, ez + 1.24, 1.83, 2.64, .10);
    for (const s of [-1, 1]) {
        box(0xb0c4b3, ex + s * .386, 1.27, ez + 1.31, .73, 2.39, .06);
        box(0xdce0bf, ex + s * .386, 1.95, ez + 1.35, .43, .5, .04);
    }
    box(0x697c71, ex, 2.78, ez + 1.25, .72, .18, .08);
    box(0xffdf91, ex, 2.79, ez + 1.3, .39, .072, .03);
    box(0xd1a277, ex + 1.23, 1.26, ez + 1.25, .22, .38, .08);
    box(0xf6dfac, ex, .065, ez + 1.51, 2.2, .12, .54);

    function planter(x, z, size, tall = false) {
        add('pot', 0xb97253, x, .32 * size, z, .93 * size, .64 * size, .93 * size);
        add('cylinder', 0xd99469, x, .62 * size, z, size, .13 * size, size);
        add('cylinder', 0x745e4e, x, .69 * size, z, .85 * size, .06, .85 * size);
        if (tall) {
            add('cylinder', 0x89694d, x, 1.18 * size, z, .22 * size, 1.42 * size, .22 * size);
            add('crown', 0x6b9674, x, 2.02 * size, z, 1.68 * size, 1.65 * size, 1.4 * size);
            add('crown', 0x8cb17f, x - .30 * size, 2.34 * size, z + .12, 1.10 * size, 1.1 * size, size);
        } else {
            for (let i = 0; i < 7; i++) {
                const angle = i * Math.PI * 2 / 7;
                add('leaf', i % 2 ? 0x79a383 : 0x518675, x + .21 * size * Math.cos(angle), .93 * size,
                    z + .21 * size * Math.sin(angle), .45 * size, .81 * size, .43 * size, .27 * Math.cos(angle), angle);
            }
        }
    }
    for (const {x, z, size, tree} of map.planters) planter(x, z, size, tree);
    for (const bench of map.benches) {
        const {x, z} = bench;
        for (let i = 0; i < 6; i++) box(0xc79d76, x, .04, z - .68 + i * .27, 3.1, .05, .25);
        for (const side of [-1, 1]) {
            box(0x586d63, x + side * .91, .28, z, .14, .52, .74);
            box(0x586d63, x + side * .91, .72, z - .34, .11, 1.02, .12);
        }
        for (let i = -1; i <= 1; i++) box(0xce925e, x, .53, z + i * .22, 2.52, .14, .19);
        for (let i = 0; i < 2; i++) box(0xdca575, x, .88 + i * .23, z - .34, 2.52, .17, .11);
    }
    const {x: mx, z: mz} = map.mirror;
    box(0xac7956, mx, .09, mz, 1.9, .17, .75);
    box(0xe8ad75, mx, 1.37, mz, 1.64, 2.67, .17);
    box(0x92bfc1, mx, 1.39, mz + .10, 1.43, 2.44, .05);
    box(0xd4e6d7, mx - .19, 1.56, mz + .14, .10, 1.12, .03, -.35);
    box(0xc1dbd5, mx + .08, 1.74, mz + .15, .06, .74, .03, -.35);

    {
        const z = -5.9;
        for (const x of [-4, 8.9]) box(0x927666, x, 2, z, .13, 4, .13);
        let last = v(-4, 3.9, z);
        for (let i = 1; i <= 12; i++) {
            const point = v(-4 + i * 12.9 / 12, 3.9 - Math.sin(i * Math.PI / 12) * .79, z);
            rod(0x62756e, last, point, .044);
            if (i % 2) {
                box(0x7d7d67, point.x, point.y - .085, z, .06, .17, .06);
                add('ball', 0xffdf8e, point.x, point.y - .21, z, .23, .26, .23);
            }
            last = point;
        }
    }
    for (let i = 0; i < 15; i++) {
        const x = (i - 7) * 4.1;
        const z = -17 - (i * 7 % 5) * 1.4;
        const height = 3 + (i * 17 % 11) * .6;
        const top = -4.3 + height / 2;
        const color = [0xaaa6b1, 0xb7aaaa, 0x9faeb0, 0xc2aea7][i % 4];
        box(color, x, top - height / 2, z, 3.1, height, 2.5);
        box(color, x + .25, top + .22, z, 1.25, .55, 1);
        for (let j = 0; j < 3; j++) {
            for (let k = 0; k < 3; k++) box(0xe2cdb6, x + (j - 1) * .72, top - 1 - k * 1.05, z + 1.26, .30, .48, .03);
        }
    }

    const pads = map.pads.map(({x, z}, index) => {
        box(0xa38c77, x, .04, z, 1.88, .13, 1.88);
        const material = new THREE.MeshLambertMaterial({color: paint[index]});
        const tile = new THREE.Mesh(shapes.box, material);
        tile.receiveShadow = true;
        tile.position.set(x, .127, z);
        tile.scale.set(1.71, .075, 1.71);
        scene.add(tile);
        for (let i = 0; i <= index; i++) {
            const col = i % 2, row = Math.floor(i / 2);
            add('cylinder', 0xffebc6, x + col * .33 - (index > 0 ? .165 : 0), .176,
                z + row * .33 - (index > 1 ? .165 : 0), .15, .025, .15);
        }
        return material;
    });
    const shared = new THREE.MeshLambertMaterial();
    for (const [shape, entries] of batches) {
        const mesh = new THREE.InstancedMesh(shapes[shape], shared, entries.length);
        mesh.castShadow = mesh.receiveShadow = true;
        entries.forEach(([matrix, color], i) => {
            mesh.setMatrixAt(i, matrix);
            mesh.setColorAt(i, new THREE.Color(color));
        });
        scene.add(mesh);
    }
    return {
        light(index) {
            pads.forEach((mat, i) => {
                mat.color.setHex(i === index ? 0xffe59b : paint[i]);
                mat.emissive.setHex(i === index ? 0xcc913c : 0x000000);
            });
        }
    };
}
