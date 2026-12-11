const keys = new Map([
    ['KeyW', [0, -1]], ['ArrowUp', [0, -1]], ['KeyS', [0, 1]], ['ArrowDown', [0, 1]],
    ['KeyA', [-1, 0]], ['ArrowLeft', [-1, 0]], ['KeyD', [1, 0]], ['ArrowRight', [1, 0]]
]);

export function movement(stick, canMove, move, interact) {
    const pressed = new Set();
    const knob = stick.querySelector('.stick-knob');
    let touchX = 0, touchZ = 0, pointer = null, lastSent = -Infinity, moving = false;
    let sentX = 0, sentZ = 0;
    function update() {
        if (!canMove()) return;
        let dx = touchX, dz = touchZ;
        for (const key of pressed) {
            const [x, z] = keys.get(key);
            dx += x;
            dz += z;
        }
        const length = Math.max(1, Math.hypot(dx, dz));
        dx /= length;
        dz /= length;
        const active = dx !== 0 || dz !== 0;
        if (!active && !moving) return;
        const now = performance.now();
        const changed = Math.hypot(dx - sentX, dz - sentZ) > .04;
        if (active && now - lastSent < (changed ? 250 : 800)) return;
        if (move(dx, dz)) {
            lastSent = now;
            sentX = dx;
            sentZ = dz;
            moving = active;
        }
    }
    function clear() {
        pressed.clear();
        touchX = touchZ = 0;
        pointer = null;
        knob.style.transform = '';
        update();
    }
    function usesOwnKeys(target) {
        return target instanceof Element && !!target.closest('input, textarea, select, dialog, [contenteditable=true], #chat-log');
    }
    window.addEventListener('keydown', event => {
        if (event.altKey || event.ctrlKey || event.metaKey || event.isComposing || usesOwnKeys(event.target) || !canMove()) return;
        if (event.code === 'KeyE' && !event.repeat) { interact(); return; }
        if (!keys.has(event.code)) return;
        event.preventDefault();
        pressed.add(event.code);
        if (!event.repeat) update();
    });
    window.addEventListener('keyup', event => { if (pressed.delete(event.code)) update(); });
    function drag(event) {
        if (pointer !== event.pointerId) return;
        const rect = stick.getBoundingClientRect();
        const x = (event.clientX - rect.left - rect.width / 2) / (rect.width * .32);
        const z = (event.clientY - rect.top - rect.height / 2) / (rect.height * .32);
        const length = Math.max(1, Math.hypot(x, z));
        touchX = x / length;
        touchZ = z / length;
        if (Math.hypot(touchX, touchZ) < .13) touchX = touchZ = 0;
        knob.style.transform = 'translate(' + (touchX * 24) + 'px,' + (touchZ * 24) + 'px)';
        update();
    }
    stick.addEventListener('pointerdown', event => {
        if (!canMove() || pointer !== null) return;
        pointer = event.pointerId;
        stick.setPointerCapture(pointer);
        drag(event);
    });
    stick.addEventListener('pointermove', drag);
    stick.addEventListener('lostpointercapture', clear);
    window.addEventListener('blur', clear);
    document.addEventListener('visibilitychange', () => { if (document.hidden) clear(); });
    document.addEventListener('focusin', event => { if (usesOwnKeys(event.target)) clear(); });
    // A held direction is a short lease on the server. Dropped or backgrounded clients stop walking.
    setInterval(update, 80);
    return clear;
}
