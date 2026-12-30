// Each page keeps its own URL scheme and view state. Only the latest render can update the DOM.
export function createRouter({root, resolve, pending, load, view = data => data, error, after, target = window}) {
    let revision = 0;
    async function render(event) {
        const current = ++revision;
        const state = resolve(event);
        if (state == null) {
            root.removeAttribute('aria-busy');
            return;
        }
        root.replaceChildren(...pending(state, event));
        root.setAttribute('aria-busy', 'true');
        try {
            const data = await load(state, event);
            if (revision !== current) return;
            // Views that consume shared state must only run for the active request.
            root.replaceChildren(...view(data, state));
            after?.(state, event);
        } catch (failure) {
            if (revision === current) root.replaceChildren(...error(failure, state, event));
        } finally {
            if (revision === current) root.removeAttribute('aria-busy');
        }
    }
    target.addEventListener('hashchange', render);
    render.dispose = () => {
        target.removeEventListener('hashchange', render);
        revision++;
        root.removeAttribute('aria-busy');
    };
    return render;
}
