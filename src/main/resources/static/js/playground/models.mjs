import * as THREE from '../../lib/three-r180/three.module.min.js';

export const outfits = {
    skin: ['포슬린', '피치', '허니', '앰버', '에스프레소'],
    hair: ['숏컷', '단발', '곱슬머리', '올림머리'],
    hairColor: ['다크 브라운', '밤색', '금발', '애쉬', '로즈'],
    top: ['민트 스웨터', '귤색 줄무늬', '크림 셔츠', '라일락 후드', '네이비 재킷'],
    bottom: ['인디고 데님', '모래색 반바지', '올리브 팬츠', '자두색 반바지'],
    shoes: ['크림', '토마토', '청록', '차콜']
};

export function wornAccessories(look) {
    return look.accessories ?? (look.accessory ? [look.accessory] : []);
}

const presets = {
    skin: [0xffe1c9, 0xf2bc96, 0xd59a69, 0xa76949, 0x724636],
    hairColor: [0x392e38, 0x94583e, 0xefc37d, 0x969aaa, 0xc77987],
    top: [0x4baf94, 0xe78b56, 0xf5dfb7, 0x9487c1, 0x344865],
    bottom: [0x385978, 0xd4af79, 0x647959, 0x974f6a],
    shoes: [0xffedcf, 0xc56150, 0x3e8b89, 0x454954]
};

export function outfitColor(look, part) {
    return look.colors?.[part] ?? presets[part][look[part]];
}

export const shapes = {
    box: new THREE.BoxGeometry(1, 1, 1),
    ball: new THREE.SphereGeometry(.5, 14, 10),
    leaf: new THREE.IcosahedronGeometry(.5, 0),
    crown: new THREE.IcosahedronGeometry(.5, 1),
    cylinder: new THREE.CylinderGeometry(.5, .5, 1, 14),
    pot: new THREE.CylinderGeometry(.5, .39, 1, 12),
    cone: new THREE.ConeGeometry(.5, 1, 10),
    ring: new THREE.TorusGeometry(.41, .085, 6, 18)
};
const materials = new Map();
function material(color) {
    if (!materials.has(color)) materials.set(color, new THREE.MeshLambertMaterial({color}));
    return materials.get(color);
}
function group(parent, x, y, z) {
    const child = new THREE.Group();
    child.position.set(x, y, z);
    parent.add(child);
    return child;
}
function part(parent, shape, color, x, y, z, w, h, d) {
    const mesh = new THREE.Mesh(shapes[shape], color.isMaterial ? color : material(color));
    mesh.position.set(x, y, z);
    mesh.scale.set(w, h, d);
    parent.add(mesh);
    return mesh;
}

export function makeAvatar(look) {
    const root = new THREE.Group();
    const body = group(root, 0, 0, 0);
    const head = group(body, 0, 1.54, 0);
    // Keep editable materials local to the avatar. Dragging the picker reuses these five.
    const paints = {};
    for (const key of Object.keys(presets)) {
        paints[key] = new THREE.MeshLambertMaterial({color: outfitColor(look, key)});
    }
    const {skin: tone, hairColor: locks, top: shirt} = paints;
    part(head, 'ball', tone, 0, .03, 0, .82, .84, .74);
    for (const side of [-1, 1]) {
        part(head, 'ball', tone, side * .39, .02, .015, .15, .22, .14);
        part(head, 'ball', 0x40333b, side * .145, .045, .342, .068, .088, .043);
        part(head, 'ball', 0xfff3db, side * .145 - .009, .063, .364, .018, .02, .012);
    }
    part(head, 'ball', tone, 0, -.016, .365, .12, .115, .12);
    part(head, 'ball', 0x9c6554, 0, -.14, .337, .094, .025, .026);
    part(head, 'ball', locks, 0, .23, -.045, .87, .56, .76);
    for (let i = -1; i <= 1; i++) {
        const fringe = part(head, 'ball', locks, i * .18, .235 + i * .028, .255, .34, .22, .2);
        fringe.rotation.z = -.23;
    }
    if (look.hair === 1) {
        for (const side of [-1, 1]) part(head, 'ball', locks, side * .34, -.025, -.04, .24, .6, .54);
        part(head, 'ball', locks, 0, -.03, -.22, .77, .59, .42);
    } else if (look.hair === 2) {
        for (let i = 0; i < 9; i++) {
            const angle = i * Math.PI * 2 / 9;
            part(head, 'crown', locks, .31 * Math.cos(angle), .28, .27 * Math.sin(angle), .36, .36, .35);
        }
    } else if (look.hair === 3) {
        part(head, 'ball', locks, 0, .52, -.16, .44, .42, .43);
        part(head, 'cylinder', 0xe7ac64, 0, .39, -.16, .32, .08, .32);
    }
    const accessories = wornAccessories(look);
    if (accessories.includes(1)) {
        part(head, 'ball', 0x496e80, 0, .33, -.015, .92, .48, .82);
        part(head, 'ball', 0x36596d, 0, .236, .35, .83, .075, .53);
    }
    if (accessories.includes(2)) {
        for (const side of [-1, 1]) part(head, 'ring', 0x49434b, .163 * side, .055, .373, .3, .3, .3);
        part(head, 'box', 0x49434b, 0, .066, .377, .095, .031, .034);
    }
    if (accessories.includes(5)) {
        part(head, 'cylinder', 0xf9b52b, 0, .51, 0, .61, .15, .61);
        for (let i = 0; i < 6; i++) {
            const angle = i * Math.PI / 3;
            const x = Math.sin(angle), z = Math.cos(angle);
            part(head, 'cone', 0xffd468, x * .24, .645, z * .24, .19, .23, .19);
            part(head, 'ball', i % 2 ? 0xa35ace : 0x28cdbb, x * .30, .514, z * .30, .085, .1, .085);
        }
    }
    if (accessories.includes(4)) {
        const halo = part(head, 'ring', 0xffc352, 0, .85, 0, .78, .78, .52);
        halo.rotation.x = -Math.PI / 2;
        for (const side of [-1, 1]) part(head, 'crown', 0xffeea5, side * .34, .87, .15, .085, .14, .085);
    }
    if (accessories.includes(3)) {
        part(body, 'box', 0xba7148, 0, 1.02, -.255, .52, .55, .26);
        for (const side of [-1, 1]) part(body, 'box', 0xae6d49, .21 * side, 1.06, .17, .06, .43, .04);
    }
    part(body, 'ball', shirt, 0, 1.01, 0, .69, .71, .45);
    part(body, 'cylinder', shirt, 0, .89, 0, .625, .34, .415);
    part(body, 'cylinder', tone, 0, 1.32, 0, .23, .16, .22);
    if (look.top === 1) {
        for (const y of [.85, .99]) part(body, 'cylinder', 0xffe6b2, 0, y, 0, .65, .056, .44);
    } else if (look.top === 3) {
        part(body, 'ball', 0x8171aa, 0, 1.26, -.12, .56, .29, .39);
    } else if (look.top === 4) {
        part(body, 'box', 0xe4c58f, 0, .98, .211, .048, .49, .027);
    }
    const arms = [], legs = [];
    for (const side of [-1, 1]) {
        const arm = group(body, side * .315, 1.19, 0);
        arms.push(arm);
        part(arm, 'ball', shirt, side * .044, -.12, 0, .21, .34, .234);
        part(arm, 'ball', tone, side * .059, -.31, 0, .16, .23, .17);
        const leg = group(body, side * .155, .72, 0);
        legs.push(leg);
        const shorts = look.bottom === 1 || look.bottom === 3;
        part(leg, 'cylinder', paints.bottom, 0, shorts ? -.14 : -.25, 0, .246, shorts ? .34 : .53, .263);
        if (shorts) part(leg, 'cylinder', tone, 0, -.39, 0, .18, .23, .19);
        part(leg, 'ball', paints.shoes, 0, -.56, .055, .26, .2, .37);
        part(leg, 'box', 0xf5e4c9, 0, -.625, .055, .235, .052, .30);
    }
    function animate(t, walking, seated, waving, gesture) {
        const stride = walking ? Math.sin(t * 10.5) : 0;
        body.position.y = seated ? -.18 : Math.abs(stride) * .047 + Math.sin(t * 2.6) * .012;
        legs[0].rotation.x = seated ? -1.35 : stride * .62;
        legs[1].rotation.x = seated ? -1.35 : -stride * .62;
        arms[0].rotation.x = -stride * .43;
        arms[1].rotation.x = waving ? -.28 : stride * .43;
        arms[1].rotation.z = waving ? 2.4 + Math.sin(t * 14) * .26 : .03;
        head.rotation.z = waving ? -.08 : Math.sin(t * 2) * .018;
        arms[0].rotation.z=-.03;
        arms[0].rotation.y=arms[1].rotation.y=body.rotation.z=0;
        if (gesture==='clap') {
            const inward=.42+.33*Math.sin(t*12);
            arms[0].rotation.x=arms[1].rotation.x=-1.35;
            arms[0].rotation.y=inward;
            arms[1].rotation.y=-inward;
        } else if (gesture==='dance' && !seated) {
            const sway=Math.sin(t*7);
            body.rotation.z=sway*.13;
            arms[0].rotation.z=-1.55+sway*.74;
            arms[1].rotation.z=1.55+sway*.74;
            body.position.y+=Math.abs(sway)*.1;
            if (!walking) legs[0].rotation.x=legs[1].rotation.x=-.25*Math.abs(sway);
        } else if (gesture==='sit' && !walking && !seated) {
            body.position.y=-.54;
            legs[0].rotation.x=legs[1].rotation.x=-1.5;
            arms[0].rotation.x=arms[1].rotation.x=-.85;
        }
    }
    return {
        root, animate,
        recolor(key, color) { paints[key].color.setHex(color); },
        dispose() {
            root.removeFromParent();
            for (const paint of Object.values(paints)) paint.dispose();
        }
    };
}
