// Both gallery and main feed keep the numeric cursor for older servers.
// Advance only after rendering succeeds, so the next scroll can retry the same page.
function bindBoardPager(container, {path, params, render, onEnd}) {
    let cursor = 1;
    let before = null;
    let loading = false;

    async function load() {
        if (loading || !cursor) return;
        loading = true;
        try {
            const query = new URLSearchParams({...params, cursor: cursor - 1});
            if (before) query.set('before', before);
            const page = await readJson(path + '?' + query);
            if (!(page.result > 0) || !Array.isArray(page.boards) || !Number.isInteger(page.nextCursor)) {
                throw new Error('게시글 목록 응답을 확인해 주세요.');
            }
            render(page);
            cursor = page.nextCursor;
            before = page.nextBefore;
            if (!cursor) {
                container.removeEventListener('scroll', onScroll);
                onEnd?.();
            }
        } catch (error) {
            console.error('게시글 조회 오류', error);
            alert('게시글을 불러오지 못했습니다. 잠시 후 다시 시도해 주세요.');
        } finally {
            loading = false;
        }
    }

    function onScroll() {
        if (container.scrollTop + container.clientHeight >= container.scrollHeight - 1) load();
    }

    container.addEventListener('scroll', onScroll);
    return load();
}
