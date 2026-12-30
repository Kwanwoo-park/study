// Broker lists use a beforeId cursor. A failed request must not advance the visible page.
export function bindEventPages({
    el, list, status, filters, request, render, pending,
    errorText = error => error.message, blockNavigation = () => false, blockRefresh = () => false,
}) {
    let cursors = [null];
    let next = null;
    let loading = false;

    function controls() {
        const disabled = blockNavigation() || loading;
        el('refresh').disabled = disabled || blockRefresh();
        el('prev').disabled = disabled || cursors.length === 1;
        el('next').disabled = disabled || next == null;
        for (const field of Object.values(filters)) field.disabled = disabled;
        list.setAttribute('aria-busy', String(loading));
    }
    async function load(index, beforeId) {
        if (loading) return;
        loading = true;
        controls();
        status.classList.remove('error');
        status.textContent = pending;
        try {
            const query = new URLSearchParams();
            for (const [key, field] of Object.entries(filters)) {
                if (field.value) query.set(key, field.value);
            }
            if (beforeId != null) query.set('beforeId', beforeId);
            const data = await request(query);
            if (!Array.isArray(data?.entries)) throw new Error('서버 응답을 확인할 수 없습니다. 다시 로그인해 주세요.');
            render(data);
            cursors.length = index;
            cursors.push(beforeId);
            next = data.nextBeforeId;
            el('page').textContent = cursors.length + ' 페이지';
        } catch (error) {
            status.classList.add('error');
            status.textContent = errorText(error);
            list.replaceChildren();
            next = null;
        } finally {
            loading = false;
            controls();
        }
    }
    function reset() {
        if (loading) return;
        cursors = [null];
        next = null;
        el('page').textContent = '1 페이지';
        return load(0, null);
    }
    el('prev').addEventListener('click', () => {
        if (cursors.length > 1) return load(cursors.length - 2, cursors.at(-2));
    });
    el('next').addEventListener('click', () => {
        if (next != null) return load(cursors.length, next);
    });
    for (const field of Object.values(filters)) field.addEventListener('change', reset);
    return {
        reset, controls,
        reload: () => load(cursors.length - 1, cursors.at(-1)),
        get first() { return cursors.length === 1; }
    };
}
