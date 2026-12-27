(() => {
    const form = document.querySelector('#search-form');
    const input = form.querySelector('#search-query');
    const list = document.querySelector('#public-terms');
    const enabled = () => ['ALL', 'BOARD'].includes(form.elements.scope.value);
    let timer, request;
    input.addEventListener('input', event => {
        clearTimeout(timer);
        request?.abort();
        list.replaceChildren();
        const query = input.value.trim();
        if (event.isComposing || !enabled() || query.length < 2 || query.length > 60) return;
        timer = setTimeout(async () => {
            if (!enabled()) return;
            request = new AbortController();
            const {signal} = request;
            try {
                const result = await fetch('/api/activity/suggest?query=' + encodeURIComponent(query), {cache:'no-store',signal});
                if (!result.ok) return;
                const terms = await result.json();
                if (!signal.aborted && enabled()) list.replaceChildren(...terms.map(term => new Option(term,term)));
            } catch { /* A missing suggestion must not interrupt normal search. */ }
        }, 350);
    });
})();
