(() => {
    const tools = document.getElementById('feed-tools');
    const side = tools.parentElement;
    const drawer = document.getElementById('feed-drawer');
    const opener = document.querySelector('.feed-tools-open');
    const compact = window.matchMedia('(max-width: 840px)');
    const tabs = [...tools.querySelectorAll('[role="tab"]')];
    const panels = tabs.map(tab => document.getElementById(tab.getAttribute('aria-controls')));
    let selected = 0;

    function activate(index) {
        selected = index;
        const visible = !compact.matches || drawer.open;
        tabs.forEach((tab, i) => {
            const active = i === selected;
            tab.setAttribute('aria-selected', String(active));
            tab.tabIndex = active ? 0 : -1;
            panels[i].hidden = !active;
            // Existing hub loaders start and cancel their requests on the native toggle event.
            const hub = panels[i].querySelector('details');
            if (hub) hub.open = active && visible;
        });
    }

    tabs.forEach((tab, index) => {
        tab.addEventListener('click', () => activate(index));
        tab.addEventListener('keydown', event => {
            const keys = {ArrowLeft:index - 1, ArrowRight:index + 1, Home:0, End:tabs.length - 1};
            if (!Object.hasOwn(keys, event.key)) return;
            event.preventDefault();
            // Move focus without querying a panel until Enter or Space activates its button.
            tabs[(keys[event.key] + tabs.length) % tabs.length].focus();
        });
    });

    opener.addEventListener('click', () => {
        if (!compact.matches || drawer.open) return;
        drawer.append(tools);
        drawer.showModal();
        opener.setAttribute('aria-expanded', 'true');
        activate(selected);
        tabs[selected].focus();
    });
    drawer.querySelector('button').addEventListener('click', () => drawer.close());
    drawer.addEventListener('click', event => {
        if (event.target === drawer && event.clientX < drawer.getBoundingClientRect().left) drawer.close();
    });
    drawer.addEventListener('close', () => {
        if (drawer.open) return;
        side.append(tools);
        opener.setAttribute('aria-expanded', 'false');
        activate(selected);
        if (compact.matches) opener.focus({preventScroll:true});
        else tabs[selected].focus({preventScroll:true});
    });
    compact.addEventListener('change', () => {
        if (drawer.open && !compact.matches) drawer.close();
        else activate(selected);
    });
})();
