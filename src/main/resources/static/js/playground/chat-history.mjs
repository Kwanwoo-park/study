const REMAINING_ROWS = 10;

export function chatHistory(list, makeRow, requestPage, showStatus) {
    const rows = new Map();
    let firstPage, nextBefore, loading, lastTop;

    function reset() {
        list.replaceChildren();
        rows.clear();
        firstPage = loading = true;
        nextBefore = null;
        lastTop = 0;
        showStatus('대화 불러오는 중…');
    }

    function load() {
        if (loading || (!firstPage && !nextBefore)) return;
        loading = true;
        showStatus('대화 불러오는 중…');
        if (!requestPage(nextBefore)) failed('잠시 후 다시 시도해 주세요.');
    }

    function failed(message) {
        loading = false;
        showStatus(message, true);
    }

    function close() {
        firstPage = loading = false;
        nextBefore = null;
        showStatus('');
    }

    list.addEventListener('scroll', () => {
        const top = list.scrollTop;
        const upwards = top < lastTop;
        lastTop = top;
        if (!upwards || !nextBefore || loading) return;
        const boundary = list.children[REMAINING_ROWS];
        if (!boundary || boundary.getBoundingClientRect().top >= list.getBoundingClientRect().top || top <= 0) load();
    }, {passive: true});

    // Both sources use ascending database IDs. A live batch can overlap the first page.
    function insert(lines) {
        if (!lines.length) return;
        let next = list.firstElementChild;
        if (next && BigInt(lines[0].id) > BigInt(list.lastElementChild.dataset.id)) next = null;
        for (const line of lines) {
            const existing = rows.get(line.id);
            if (existing) {
                // The snapshot recognizes an author's message from a previous socket.
                if (line.mine) makeRow(line, existing);
                continue;
            }
            const id = BigInt(line.id);
            while (next && BigInt(next.dataset.id) < id) next = next.nextElementSibling;
            const row = makeRow(line);
            row.dataset.id = line.id;
            list.insertBefore(row, next);
            rows.set(line.id, row);
        }
    }

    function atBottom() {
        return list.scrollHeight - list.scrollTop - list.clientHeight < 40;
    }

    function page({lines, nextBefore: cursor}) {
        const follow = firstPage && atBottom();
        const anchor = list.firstElementChild;
        const priorTop = anchor?.getBoundingClientRect().top;
        insert(lines);
        if (follow) list.scrollTop = list.scrollHeight;
        else if (anchor) list.scrollTop += anchor.getBoundingClientRect().top - priorTop;
        lastTop = list.scrollTop;
        firstPage = loading = false;
        nextBefore = cursor;
        showStatus(cursor ? '위로 올려 이전 대화 보기' : '', false, rows.size === 0);
    }

    function live(lines) {
        const follow = atBottom();
        insert(lines);
        if (follow) {
            list.scrollTop = list.scrollHeight;
            lastTop = list.scrollTop;
        }
    }

    return {reset, page, live, load, failed, close};
}
