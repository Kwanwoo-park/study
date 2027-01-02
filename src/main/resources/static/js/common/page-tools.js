(() => {
    const side = document.querySelector('.tools-side');
    if (!side) return;
    const panel = side.querySelector('.tools-panel');
    const drawer = document.getElementById('tools-drawer');
    const opener = document.querySelector('.tools-open');
    const compact = window.matchMedia('(max-width: 840px)');
    const drawerOnly = side.closest('.tools-compact');

    function sync() {
        side.hidden = compact.matches || Boolean(drawerOnly);
        opener.hidden = !side.hidden;
        if (!side.hidden && drawer.open) drawer.close();
        // Keep one copy of forms, their values and their event listeners across layouts.
        const target = drawer.open ? drawer : side;
        if (panel.parentElement !== target) target.append(panel);
        opener.setAttribute('aria-expanded', String(drawer.open));
        panel.dispatchEvent(new CustomEvent('toolsvisibilitychange', {detail: !side.hidden || drawer.open}));
    }

    function open() {
        if (!side.hidden || drawer.open) return;
        drawer.append(panel);
        drawer.showModal();
        sync();
        panel.querySelector('[role="tab"][aria-selected="true"]')?.focus();
    }

    opener.addEventListener('click', open);
    drawer.addEventListener('click', event => {
        if (event.target.closest('button[data-tools-dismiss], [data-tools-dismiss] button, a[href]') ||
            (event.target === drawer && event.clientX < drawer.getBoundingClientRect().left)) {
            drawer.close();
        }
    });
    drawer.addEventListener('close', () => {
        if (drawer.open) return;
        sync();
        const focus = side.hidden ? opener : panel.querySelector('[aria-selected="true"], summary, a[href], button:not([hidden])');
        focus?.focus({preventScroll: true});
    });
    compact.addEventListener('change', sync);
    sync();
    if (panel.hasAttribute('data-auto-open')) open();
})();
