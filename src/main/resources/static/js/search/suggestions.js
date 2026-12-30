(() => {
    const form = document.querySelector('#search-form');
    const input = form.querySelector('#search-query');
    const list = document.querySelector('#public-terms');
    const enabled = () => ['ALL', 'BOARD'].includes(form.elements.scope.value);
    const request = StudyClient.latestRead();
    const pending = StudyUI.debounce(async query => {
        if (!enabled()) return;
        const signal = request.start();
        try {
            const terms = await StudyClient.getJson('/api/activity/suggest?query=' + encodeURIComponent(query),
                {cache: 'no-store', signal});
            if (!signal.aborted && enabled()) list.replaceChildren(...terms.map(term => new Option(term,term)));
        } catch { /* A missing suggestion must not interrupt normal search. */ }
    }, 350);
    input.addEventListener('input', event => {
        pending.cancel();
        request.cancel();
        list.replaceChildren();
        const query = input.value.trim();
        if (event.isComposing || !enabled() || query.length < 2 || query.length > 60) return;
        pending.schedule(query);
    });
})();
