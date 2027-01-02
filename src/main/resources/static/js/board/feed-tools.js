(() => {
    const tools = document.getElementById('feed-tools');
    let visible = !tools.parentElement.hidden;
    const tabs = [...tools.querySelectorAll('[role="tab"]')];
    const panels = tabs.map(tab => document.getElementById(tab.getAttribute('aria-controls')));
    let selected = 0;

    function activate(index) {
        selected = index;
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

    tools.addEventListener('toolsvisibilitychange', event => {
        visible = event.detail;
        activate(selected);
    });
})();
