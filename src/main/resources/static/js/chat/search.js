(() => {
    const dialog = document.getElementById('chat-search-dialog');
    const form = document.getElementById('chat-search-form');
    const {query, from, to} = form.elements;
    const period = form.querySelector('details');
    const range = document.getElementById('chat-search-range');
    const clearDates = document.getElementById('chat-search-clear-dates');
    const status = document.getElementById('chat-search-status');
    const list = document.getElementById('chat-search-results');
    const muted = document.getElementById('chat-push-muted');
    const pushStatus = document.getElementById('chat-push-status');
    const roomId = document.getElementById('room').value;
    const dateFormat = new Intl.DateTimeFormat('ko-KR', {dateStyle: 'medium', timeStyle: 'short'});
    let request;
    let updatingMute = false;

    document.getElementById('chat-search-open').addEventListener('click', () => {
        cancelSearch();
        updateDates();
        dialog.showModal();
        updateMute();
    });
    document.getElementById('chat-search-close').addEventListener('click', () => dialog.close());
    dialog.addEventListener('close', () => {
        if (!dialog.open) cancelSearch();
    });

    function cancelSearch() {
        if (!request) return;
        request.abort();
        request = null;
        list.removeAttribute('aria-busy');
        status.textContent = '';
    }

    from.addEventListener('input', updateDates);
    to.addEventListener('input', updateDates);
    clearDates.addEventListener('click', () => {
        from.value = '';
        to.value = '';
        updateDates();
        from.focus();
    });
    function updateDates() {
        from.max = to.value;
        to.min = from.value;
        clearDates.hidden = !from.value && !to.value;
        if (from.value && to.value) range.textContent = `${from.value} ~ ${to.value}`;
        else if (from.value) range.textContent = `${from.value}부터`;
        else if (to.value) range.textContent = `${to.value}까지`;
        else range.textContent = '전체 기간';
    }

    form.addEventListener('invalid', event => {
        if (event.target === from || event.target === to) period.open = true;
    }, true);
    query.addEventListener('input', () => query.setCustomValidity(''));
    form.addEventListener('submit', async event => {
        event.preventDefault();
        const term = query.value.trim();
        if (!term) {
            query.setCustomValidity('검색어를 입력해 주세요.');
            query.reportValidity();
            return;
        }

        cancelSearch();
        const current = new AbortController();
        request = current;
        const params = new URLSearchParams({roomId, query: term});
        if (from.value) params.set('from', from.value);
        if (to.value) params.set('to', to.value);
        list.replaceChildren();
        list.setAttribute('aria-busy', 'true');
        status.textContent = '검색 중입니다.';

        try {
            const response = await fetch(`/api/chat/messages/search?${params}`, {
                cache: 'no-store', signal: current.signal,
            });
            if (!response.ok) throw new Error();
            const matches = await response.json();
            if (current.signal.aborted || !dialog.open) return;
            const pattern = new RegExp(term.replace(/[.*+?^${}()|[\]\\]/g, '\\$&'), 'giu');
            for (const match of matches) list.append(resultRow(match, pattern));
            status.textContent = matches.length ? `최근 검색 결과 ${matches.length}개` : '검색 결과가 없습니다.';
        } catch {
            if (!current.signal.aborted && dialog.open) status.textContent = '검색 결과를 불러오지 못했습니다.';
        } finally {
            if (request === current) {
                list.removeAttribute('aria-busy');
                if (!dialog.open) status.textContent = '';
                request = null;
            }
        }
    });

    function resultRow(match, pattern) {
        const item = document.createElement('li');
        const button = document.createElement('button');
        button.type = 'button';
        button.className = 'chat-search-hit';
        const sentAt = Date.parse(match.sentAt);
        if (Number.isFinite(sentAt)) {
            const time = document.createElement('time');
            time.dateTime = match.sentAt;
            time.textContent = dateFormat.format(sentAt);
            button.append(time);
        }
        const excerpt = document.createElement('span');
        excerpt.className = 'chat-search-excerpt';
        highlight(excerpt, match.text, pattern);
        button.append(excerpt);
        button.addEventListener('click', () => {
            dialog.close();
            jumpToChatReference(match.id);
        });
        item.append(button);
        return item;
    }

    function highlight(excerpt, message, pattern) {
        let start = 0;
        for (const match of message.matchAll(pattern)) {
            const mark = document.createElement('mark');
            mark.textContent = match[0];
            excerpt.append(message.slice(start, match.index), mark);
            start = match.index + match[0].length;
        }
        excerpt.append(message.slice(start));
    }

    muted.addEventListener('change', () => updateMute(muted.checked));
    async function updateMute(enabled) {
        if (updatingMute) return;
        updatingMute = true;
        muted.disabled = true;
        try {
            const options = enabled === undefined ? {cache: 'no-store'} : {
                method: 'PUT', headers: {'Content-Type': 'application/json'}, body: JSON.stringify({enabled}),
            };
            const response = await fetch(`/api/mobile/push/rooms/${encodeURIComponent(roomId)}/mute`, options);
            if (!response.ok) throw new Error();
            muted.checked = (await response.json()).enabled;
            pushStatus.textContent = '';
        } catch {
            if (enabled !== undefined) muted.checked = !enabled;
            pushStatus.textContent = '채팅방 알림 설정을 확인하지 못했습니다.';
        } finally {
            updatingMute = false;
            muted.disabled = false;
        }
    }
})();
