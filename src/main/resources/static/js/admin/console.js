(() => {
    const directory = document.getElementById('admin-tools');
    const link = document.querySelector('[data-admin-directory]');
    if (!directory || !link) return;

    function sync() {
        link.setAttribute('aria-expanded', String(directory.open));
    }
    link.setAttribute('aria-controls', directory.id);
    directory.addEventListener('toggle', sync);
    link.addEventListener('click', event => {
        if (event.defaultPrevented || event.button !== 0 ||
            event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) return;
        event.preventDefault();
        directory.open = !directory.open;
        if (directory.open) {
            directory.querySelector('summary').focus({preventScroll: true});
            directory.scrollIntoView({block: 'start'});
        }
    });
    sync();
})();
