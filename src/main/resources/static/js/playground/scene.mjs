import * as THREE from '../../lib/three-r180/three.module.min.js';
import {makeAvatar, shapes} from './models.mjs?v=20261219-collab';
import {buildGarden} from './garden.mjs?v=20261219-collab';

const yaw = .26;
const east = Math.cos(yaw), south = Math.sin(yaw);
export function walkingDirection(dx, dz) {
    return {dx: dx * east + dz * south, dz: dz * east - dx * south};
}

export function rendererFor(canvas) {
    const renderer = new THREE.WebGLRenderer({canvas, antialias: true, alpha: true, powerPreference: 'low-power'});
    renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 1.6));
    return renderer;
}
export function illuminate(scene, shadows = false) {
    scene.add(new THREE.HemisphereLight(0xfff6e8, 0xc0aba1, 1.6));
    const sun = new THREE.DirectionalLight(0xffebd0, 2);
    sun.position.set(-12, 20, 10);
    if (shadows) {
        sun.castShadow = true;
        Object.assign(sun.shadow.camera, {left: -15, right: 15, top: 14, bottom: -14, near: 1, far: 57});
        sun.shadow.camera.updateProjectionMatrix();
        sun.shadow.mapSize.set(1024, 1024);
        sun.shadow.bias = -.0004;
        sun.shadow.normalBias = .025;
    }
    scene.add(sun);
}

export function createWorld(canvas, labels) {
    const scene = new THREE.Scene();
    scene.fog = new THREE.Fog(0xead1c0, 25, 54);
    illuminate(scene, true);
    const renderer = rendererFor(canvas);
    renderer.shadowMap.enabled = true;
    renderer.shadowMap.autoUpdate = false;
    const camera = new THREE.OrthographicCamera(-12, 12, 7.5, -7.5, .1, 120);
    const target = new THREE.Vector3();
    const point = new THREE.Vector3();
    const actors = new Map();
    const shadow = new THREE.MeshBasicMaterial({color: 0xa78e79, transparent: true, opacity: .45, depthWrite: false});
    let garden, self, width = 1, height = 1, compact = false, last = 0, fitted = false;

    function resize() {
        width = Math.max(1, canvas.clientWidth);
        height = Math.max(1, canvas.clientHeight);
        compact = width < 640;
        const aspect = width / height;
        const half = compact ? Math.min(10, Math.max(5.8, 5.1 / aspect)) : Math.max(6.1, 12.8 / aspect);
        camera.top = half;
        camera.bottom = -half;
        camera.right = half * aspect;
        camera.left = -camera.right;
        camera.updateProjectionMatrix();
        renderer.setSize(width, height, false);
    }
    const observer = new ResizeObserver(resize);
    observer.observe(canvas);
    resize();
    function remove(id) {
        const actor = actors.get(id);
        actor.label.remove();
        actor.avatar.dispose();
        scene.remove(actor.group);
        actors.delete(id);
    }
    function setPlayers(players) {
        const ids = new Set(players.map(player => player.id));
        for (const id of actors.keys()) if (!ids.has(id)) remove(id);
        for (const p of players) {
            const look = JSON.stringify(p.look);
            let actor = actors.get(p.id);
            if (!actor) {
                const group = new THREE.Group();
                group.position.set(p.x, .04, p.z);
                const blob = new THREE.Mesh(shapes.cylinder, shadow);
                blob.scale.set(.86, .012, .54);
                group.add(blob);
                scene.add(group);
                const label = document.createElement('div');
                label.className = 'actor-label' + (p.id === self ? ' mine' : '');
                const name = document.createElement('span');
                name.className = 'actor-name';
                const bubble = document.createElement('span');
                bubble.className = 'actor-bubble';
                bubble.hidden = true;
                label.append(bubble, name);
                labels.append(label);
                actor = {group, label, name, bubble, expires: 0};
                actors.set(p.id, actor);
            }
            if (actor.name.textContent !== p.name) {
                actor.name.textContent = p.name;
                actor.name.title = p.name;
            }
            actor.name.classList.toggle('in-voice', Boolean(p.voiceId));
            if (actor.look !== look) {
                actor.avatar?.dispose();
                actor.avatar = makeAvatar(p.look);
                actor.avatar.root.rotation.y = p.angle;
                actor.group.add(actor.avatar.root);
                actor.look = look;
            }
            actor.pose = p;
        }
    }
    function draw(time) {
        if (document.hidden || !garden) return;
        const dt = Math.min(.15, (time - last) / 1000);
        last = time;
        const blend = 1 - Math.exp(-16 * dt);
        const mine = actors.get(self);
        const tx = compact && mine ? mine.pose.x * .81 : 0;
        const tz = compact && mine ? mine.pose.z * .69 : -.25;
        if (!fitted) { target.set(tx, .5, tz); fitted = true; }
        target.x += (tx - target.x) * blend;
        target.z += (tz - target.z) * blend;
        camera.position.set(target.x + 18 * south, target.y + 14, target.z + 18 * east);
        camera.lookAt(target);
        camera.updateMatrixWorld();
        for (const actor of actors.values()) {
            const {group, pose, avatar, label, bubble} = actor;
            group.position.x += (pose.x - group.position.x) * blend;
            group.position.z += (pose.z - group.position.z) * blend;
            const angle = pose.angle - avatar.root.rotation.y;
            avatar.root.rotation.y += Math.atan2(Math.sin(angle), Math.cos(angle)) * blend;
            avatar.animate(time / 1000, pose.walking, pose.seated, pose.waving, pose.gesture);
            point.copy(group.position);
            point.y += pose.seated ? 1.95 : 2.18;
            point.project(camera);
            label.hidden = Math.abs(point.x) > .99 || Math.abs(point.y) > .99;
            label.style.left = ((point.x + 1) * width / 2).toFixed(1) + 'px';
            label.style.top = ((1 - point.y) * height / 2).toFixed(1) + 'px';
            if (!bubble.hidden && time >= actor.expires) bubble.hidden = true;
        }
        renderer.render(scene, camera);
    }
    renderer.setAnimationLoop(draw);
    return {
        enter(map, id) {
            self = id;
            for (const key of actors.keys()) remove(key);
            if (!garden) {
                garden = buildGarden(scene, map);
                renderer.shadowMap.needsUpdate = true;
            }
            fitted = false;
        },
        setPlayers,
        photograph() {
            renderer.render(scene,camera);
            return canvas.toDataURL('image/jpeg',.90);
        },
        pause(value) { renderer.setAnimationLoop(value ? null : draw); },
        light(index) { garden?.light(index); },
        nearMirrorClick(event, map) {
            const bounds = canvas.getBoundingClientRect();
            point.set(map.mirror.x, 1.5, map.mirror.z).project(camera);
            const x = bounds.left + (point.x + 1) * width / 2;
            const y = bounds.top + (1 - point.y) * height / 2;
            const unit = height / (camera.top - camera.bottom);
            return Math.abs(event.clientX - x) < unit && Math.abs(event.clientY - y) < unit * 1.3;
        },
        say(line) {
            const actor = actors.get(line.from);
            if (!actor) return;
            actor.bubble.textContent = line.text;
            actor.bubble.hidden = false;
            actor.expires = performance.now() + 5000;
        }
    };
}

export function createPreview(canvas) {
    const renderer = rendererFor(canvas);
    const scene = new THREE.Scene();
    illuminate(scene);
    const camera = new THREE.PerspectiveCamera(30, 1, .1, 30);
    camera.position.set(0, 1.85, 5.85);
    camera.lookAt(0, 1.07, 0);
    const base = new THREE.Mesh(shapes.cylinder, new THREE.MeshLambertMaterial({color: 0xc8a87e}));
    base.scale.set(1.8, .14, 1.5);
    base.position.y = -.07;
    scene.add(base);
    let avatar, heading = -.23, walking = false, dragX;
    canvas.addEventListener('pointerdown', e => { dragX = e.clientX; canvas.setPointerCapture(e.pointerId); });
    canvas.addEventListener('pointermove', e => {
        if (dragX === undefined) return;
        heading += (e.clientX - dragX) * .017;
        dragX = e.clientX;
    });
    canvas.addEventListener('lostpointercapture', () => { dragX = undefined; });
    function render(time) {
        if (!avatar || document.hidden) return;
        const w = canvas.clientWidth, h = canvas.clientHeight;
        if (w < 1 || h < 1) return;
        const ratio = renderer.getPixelRatio();
        if (canvas.width !== Math.floor(w * ratio) || canvas.height !== Math.floor(h * ratio)) {
            renderer.setSize(w, h, false);
        }
        camera.aspect = w / h;
        camera.updateProjectionMatrix();
        avatar.root.rotation.y = heading;
        avatar.animate(time / 1000, walking, false, false);
        renderer.render(scene, camera);
    }
    return {
        wear(look) {
            avatar?.dispose();
            avatar = makeAvatar(look);
            scene.add(avatar.root);
            renderer.setAnimationLoop(render);
        },
        recolor(key, color) { avatar.recolor(key, color); },
        rotate() { heading += Math.PI / 4; },
        walk(value) { walking = value; },
        pause() { renderer.setAnimationLoop(null); }
    };
}
