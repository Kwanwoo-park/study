// A new target owns its cursor, pending read and scroll listener. Never advance before a page renders.
export function createCursorList({list, scrollArea = list, label, threshold = 10, read, render, after, onEnd}, env = window) {
    let current;
    const more = env.StudyUI.pageControl(list, label, load);

    function close() {
        current?.controller.abort();
        current = null;
        scrollArea.removeEventListener('scroll', scroll);
        list.replaceChildren();
    }

    function open(context = {}) {
        close();
        current = {...context, controller: new AbortController(), nextCursor: 1, loading: false};
        scrollArea.addEventListener('scroll', scroll);
        return load();
    }

    function scroll() {
        if (scrollArea.scrollTop + scrollArea.clientHeight >= scrollArea.scrollHeight - threshold) load();
    }

    async function load() {
        const page = current;
        if (!page?.nextCursor || page.loading) return;
        page.loading = true;
        more.pending();
        try {
            const data = await read(page, page.controller.signal);
            if (page !== current) return;
            if (!Number.isInteger(data?.nextCursor) || data.nextCursor < 0) throw new Error('목록 응답을 확인해 주세요.');
            more.remove();
            render(data, page);
            page.nextCursor = data.nextCursor;
            if (page.nextCursor) more.show();
            else {
                scrollArea.removeEventListener('scroll', scroll);
                onEnd?.();
            }
            await after?.(data, page);
        } catch (error) {
            if (current === page) {
                env.console?.error(error);
                if (page.nextCursor) more.show(true);
            }
        } finally {
            page.loading = false;
        }
    }

    return {open, close, get current() { return current; }};
}
