(() => {
    const card = document.querySelector('.daily-quote');
    if (!card) return;

    let nextChange = Number(card.dataset.nextChange);
    let timer;
    let loading = false;

    function render(quote) {
        const date = card.querySelector('time');
        date.dateTime = quote.date;
        date.textContent = quote.date;
        card.querySelector('blockquote').textContent = quote.text;
        card.querySelector('.quote-author').textContent = quote.author;
        card.querySelector('.quote-source').href = quote.url;
        card.querySelector('cite').textContent = quote.source;
        card.querySelector('.quote-kind').hidden = !quote.paraphrased;
        card.querySelector('.quote-credit').hidden = quote.paraphrased;
        card.hidden = false;
    }

    async function refresh() {
        clearTimeout(timer);
        if (document.hidden || loading) return;
        if (Date.now() >= nextChange) {
            loading = true;
            try {
                const response = await fetch('/api/mobile/daily-quote', {cache: 'no-store'});
                if (response.status >= 400 && response.status < 500) {
                    card.hidden = true;
                    nextChange = Infinity;
                    return;
                }
                if (!response.ok) throw new Error();
                const quote = await response.json();
                render(quote);
                nextChange = Math.max(quote.nextChangeAt, Date.now() + 60000);
            } catch {
                // Never replace the feed with an error or present yesterday's quote as today's.
                card.hidden = true;
                nextChange = Date.now() + 300000;
            } finally {
                loading = false;
            }
        }
        if (Number.isFinite(nextChange)) timer = setTimeout(refresh, Math.max(0, nextChange - Date.now()));
    }

    document.addEventListener('visibilitychange', refresh);
    window.addEventListener('pageshow', refresh);
    refresh();
})();
