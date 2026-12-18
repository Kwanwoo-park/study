import * as THREE from '../../lib/three-r180/three.module.min.js';
import {makeAvatar, shapes} from './models.mjs?v=20261219-collab';
import {illuminate, rendererFor} from './scene.mjs?v=20261219-collab';

// Two small floating stages, independent of the players' saved garden positions.
export function battleStage(canvas) {
    const renderer = rendererFor(canvas);
    const scene = new THREE.Scene();
    illuminate(scene);
    const camera = new THREE.OrthographicCamera(-4, 4, 1.6, -1.6, .1, 32);
    camera.position.set(0, 3.4, 10);
    camera.lookAt(0, 1.09, 0);
    const reduced = matchMedia('(prefers-reduced-motion: reduce)');
    const materials = new Map();
    const fireColors = [0xff522c, 0xffa528, 0xffec83];
    const palettes = {
        FLAME: fireColors, TIDE: [0x298bff, 0x54dcff, 0xbdf7ff],
        QUAKE: [0xb27145, 0xffcc82, 0xe69754], GUST: [0x6bffdc, 0xb7fff3, 0xffffff],
        VOLT: [0xffcb2e, 0xffef70, 0xffffe2], ROOT: [0x58c949, 0xb9ef6c, 0x85e8a4],
        PULSE: [0xffef7b], METEOR: [0xff845d], BLOOM: [0x84ffc1]
    };
    function glow(color) {
        if (!materials.has(color)) materials.set(color, new THREE.MeshBasicMaterial({color}));
        return materials.get(color);
    }

    function part(parent, shape, color, x, y, z, w, h, depth) {
        if (!materials.has(color)) materials.set(color, new THREE.MeshLambertMaterial({color}));
        const mesh = new THREE.Mesh(shapes[shape], materials.get(color));
        mesh.position.set(x, y, z);
        mesh.scale.set(w, h, depth);
        parent.add(mesh);
        return mesh;
    }

    function cloud() {
        const root = new THREE.Group();
        const body = new THREE.Group();
        root.add(body);
        part(body, 'ball', 0xfff6ff, 0, 1, 0, 1.23, 1.16, 1.05);
        for (const side of [-1, 1]) {
            part(body, 'ball', 0xf3efff, .49 * side, .85, 0, .65, .68, .7);
            part(body, 'ball', 0xffc569, .22 * side, .41, .08, .34, .24, .4);
            part(body, 'ball', 0x392a57, .175 * side, 1.04, .49, .09, .15, .064);
            part(body, 'ball', 0xff9f9a, .31 * side, .92, .447, .15, .068, .05);
            part(body, 'leaf', 0x89e0c2, .13 * side, 1.68, 0, .24, .46, .2).rotation.z = -side * .97;
        }
        part(body, 'ball', 0x6e3b58, 0, .92, .523, .1, .065, .026);
        part(body, 'leaf', 0xffd167, 0, 1.42, .34, .19, .26, .12);
        return {
            root,
            animate(t) { body.position.y = Math.sin(t * 3) * .085; body.rotation.z = Math.sin(t * 2) * .06; },
            dispose() { root.removeFromParent(); }
        };
    }

    function side(sign, color) {
        const base = new THREE.Group();
        scene.add(base);
        part(base, 'cylinder', 0x423859, 0, -.08, 0, 2.16, .18, 1.84);
        part(base, 'cylinder', color, 0, .01, 0, 2.2, .095, 1.9);
        part(base, 'cylinder', 0xffe4c5, 0, .062, 0, 1.98, .04, 1.7);
        part(base, 'cylinder', 0xbe9585, 0, .088, 0, .98, .01, .58);
        const shield = new THREE.Mesh(shapes.ball, new THREE.MeshBasicMaterial({
            transparent: true, opacity: .4, color: 0x7cf6ff, depthWrite: false, wireframe: true
        }));
        shield.scale.set(2.1, 2.48, 2);
        shield.position.y = 1.15;
        base.add(shield);
        const sparks = Array.from({length: 12}, () => {
            const spark = new THREE.Mesh(shapes.leaf, glow(0xffef7b));
            scene.add(spark);
            return spark;
        });
        const embers = new THREE.Group();
        base.add(embers);
        for (let i = 0; i < 9; i++) {
            const ember = new THREE.Mesh(shapes.leaf, glow(fireColors[i % 3]));
            const angle = i * Math.PI * 2 / 9;
            ember.position.set(.62 * Math.cos(angle), 0, .54 * Math.sin(angle));
            ember.rotation.z = -.28 * Math.cos(angle);
            embers.add(ember);
        }
        return {base, sign, shield, sparks, embers};
    }

    const actors = [side(1, 0x5cdeb6), side(-1, 0xff8f86)];
    let width, height, running = false, started = -Infinity, lastFrame = 0;
    function resize() {
        width = canvas.clientWidth;
        height = canvas.clientHeight;
        if (!width || !height) return;
        const aspect = width / height;
        const half = Math.max(1.44, 2.94 / aspect);
        camera.top = half; camera.bottom = -half;
        camera.right = half * aspect; camera.left = -camera.right;
        camera.updateProjectionMatrix();
        renderer.setSize(width, height, false);
        for (const actor of actors) actor.base.position.x = -actor.sign * camera.right * .5;
    }

    function burnEffect(embers, progress) {
        embers.visible = progress > .55 && progress < 1;
        if (!embers.visible) return;
        const rise = (progress - .55) / .45;
        for (let i = 0; i < embers.children.length; i++) {
            const ember = embers.children[i];
            const size = Math.sin(rise * Math.PI) * (.15 + i % 3 * .04);
            ember.position.y = .15 + rise * (.8 + .4 * Math.sin(i * 4));
            ember.scale.set(size, size * 2, size);
        }
    }

    function elementEffect(spark, move, origin, i, p) {
        const x = origin * (1 - 2 * p);
        const arc = Math.sin(p * Math.PI);
        const angle = i * 2.4 + p * 13;
        switch (move) {
            case 'FLAME':
                spark.position.set(x, 1.15 + .58 * arc + .11 * Math.sin(angle), .54 + .12 * Math.cos(angle));
                spark.scale.setScalar((1 - i / 14) * .48);
                break;
            case 'TIDE':
                spark.position.set(x, .7 + arc * (.7 + .5 * Math.cos(angle)), .42 + .26 * Math.sin(angle));
                spark.scale.set(.38, .52 * arc, .32);
                break;
            case 'QUAKE': {
                const lift = Math.sin(Math.PI * Math.min(1, p * 1.8));
                spark.position.set(origin * (1 - 2 * i / 11), .18 + lift * .38, .14 + .4 * Math.sin(i * 2));
                spark.rotation.set(0, i, -.2 * Math.cos(i));
                spark.scale.set(.49 * lift, 1.28 * lift, .48 * lift);
                break;
            }
            case 'GUST':
                spark.position.set(x + .5 * Math.cos(angle), .35 + (i % 6) * .27, .34 + .55 * Math.sin(angle));
                spark.rotation.set(0, -angle, .2);
                spark.scale.set(.94 * arc, .09, .1);
                break;
            case 'VOLT': {
                // Each shard bridges the endpoints of one segment of a zigzag.
                const length = -2 * origin / 12;
                const slope = i % 2 ? -.42 : .42;
                spark.position.set(origin + length * (i + .5), 1.25 + .25 * Math.sin(p * 7), .55);
                spark.rotation.set(0, 0, Math.atan2(slope, length));
                spark.scale.set(Math.hypot(length, slope) * 1.36, .23 * arc, .14);
                break;
            }
            case 'ROOT': {
                const twist = i * 1.1 + p * 4;
                spark.position.set(-origin + .6 * Math.cos(twist), .14 + i * .125 * arc, .55 * Math.sin(twist));
                spark.rotation.set(twist, 0, i % 2 ? -.85 : .85);
                spark.scale.set(.29 * arc, .62 * arc, .21 * arc);
                break;
            }
        }
    }

    function effects(actor, progress) {
        const {sparks, sign, base, data, embers} = actor;
        const move = data.last;
        actor.shield.visible = move === 'SHIELD' && progress < (actor.pierced ? .58 : 1);
        burnEffect(embers, data.burnDamage ? progress : 0);
        const palette = palettes[move];
        for (let i = 0; i < sparks.length; i++) {
            const spark = sparks[i];
            const p = (progress - i * .022) * 1.36;
            spark.visible = Boolean(palette) && p > 0 && p < 1;
            if (!spark.visible) continue;
            spark.material = glow(palette[i % palette.length]);
            spark.rotation.set(i + p * 5, p * 9, i + p * 6);
            if (move === 'BLOOM') {
                const a = i * 2.4 + p * 3;
                spark.position.set(base.position.x + .68 * Math.cos(a), .2 + p * 2.1, .68 * Math.sin(a));
                spark.scale.setScalar(.19 * Math.sin(p * Math.PI));
            } else if (move === 'PULSE' || move === 'METEOR') {
                const meteor = move === 'METEOR';
                const x = base.position.x * (1 - 2 * p);
                const y = 1.2 + Math.sin(p * Math.PI) * (meteor ? 1.18 : .36);
                spark.position.set(x + sign * .09 * Math.cos(i), y + .16 * Math.sin(i * 2), .42 + .18 * Math.sin(i));
                spark.scale.setScalar((meteor ? .54 : .35) * (1 - i / 14));
            } else {
                elementEffect(spark, move, base.position.x, i, p);
            }
        }
    }

    function render(time) {
        if (document.hidden || time - lastFrame < 30) return;
        lastFrame = time;
        if (width !== canvas.clientWidth || height !== canvas.clientHeight) resize();
        if (!width || !height) return;
        const p = reduced.matches ? 1 : Math.max(0, Math.min(1, (time - started) / 940));
        for (const actor of actors) {
            const {data, avatar, sign} = actor;
            const casting = Math.sin(Math.min(1, p * 2) * Math.PI);
            const hit = data.damage ? Math.sin(Math.max(0, p - .66) * Math.PI / .34) : 0;
            const won = actor.won && !reduced.matches && p === 1;
            avatar.root.position.x = sign * (casting * .31 - hit * .22);
            avatar.root.position.y = .05 + casting * .16 + (won ? Math.abs(Math.sin(time / 300)) * .17 : 0);
            avatar.root.rotation.z = sign * (hit * .25 - casting * .13 + (data.hp ? 0 : .36));
            avatar.animate(reduced.matches ? 0 : time / 1000, casting > .1, false, won || casting > .25);
            effects(actor, p);
        }
        renderer.render(scene, camera);
    }

    return {
        show(me, rival, result, animate) {
            [me, rival].forEach((data, index) => {
                const actor = actors[index];
                const look = data.avatar.look;
                const key = JSON.stringify(look ?? null);
                if (actor.key !== key) {
                    actor.avatar?.dispose();
                    actor.avatar = look ? makeAvatar(look) : cloud();
                    actor.avatar.root.rotation.y = actor.sign * (look ? .75 : .45);
                    actor.base.add(actor.avatar.root);
                    actor.key = key;
                }
                actor.data = data;
                actor.pierced = (index ? me : rival).last === 'QUAKE';
                actor.won = result === (index ? 'loss' : 'win');
            });
            if (!me.last) started = -Infinity;
            else if (animate) started = performance.now();
            if (!running) {
                running = true;
                renderer.setAnimationLoop(render);
            }
        },
        pause() {
            renderer.setAnimationLoop(null);
            running = false;
            started = -Infinity;
        }
    };
}
