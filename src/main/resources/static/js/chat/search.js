(() => {
    const dialog = document.getElementById('chat-search-dialog');
    const form = document.getElementById('chat-search-form');
    const status = document.getElementById('chat-search-status');
    const list = document.getElementById('chat-search-results');
    const muted = document.getElementById('chat-push-muted');
    const pushStatus = document.getElementById('chat-push-status');
    const roomId = document.getElementById('room').value;
    let request;

    document.getElementById('chat-search-open').addEventListener('click', () => {
        dialog.showModal();
        updateMute();
    });
    document.getElementById('chat-search-close').addEventListener('click', () => dialog.close());
    dialog.addEventListener('close', () => request?.abort());
    form.addEventListener('submit', async event => {
        event.preventDefault();
        request?.abort();
        request = new AbortController();
        const params = new URLSearchParams({roomId});
        for (const [field, value] of new FormData(form)) {
            if (value) params.set(field, value);
        }
        list.replaceChildren();
        status.textContent = '검색 중입니다.';

        try {
            const response = await fetch(`/api/chat/messages/search?${params}`, {
                cache: 'no-store', signal: request.signal,
            });
            if (!response.ok) throw new Error();
            const matches = await response.json();
            status.textContent = matches.length ? `최근 검색 결과 ${matches.length}개` : '검색 결과가 없습니다.';
            for (const match of matches) {
                const item = document.createElement('li');
                const button = document.createElement('button');
                button.className = 'btn btn-link text-start';
                button.type = 'button';
                button.textContent = `${new Date(match.sentAt).toLocaleString('ko-KR')} · ${match.text}`;
                button.addEventListener('click', () => {
                    dialog.close();
                    jumpToChatReference(match.id);
                });
                item.append(button);
                list.append(item);
            }
        } catch (error) {
            if (error.name !== 'AbortError') status.textContent = '검색 결과를 불러오지 못했습니다.';
        }
    });

    muted.addEventListener('change', () => updateMute(muted.checked));

    async function updateMute(enabled) {
        muted.disabled = true;
        try {
            const options = enabled === undefined ? {cache: 'no-store'} : {
                method: 'PUT', headers: {'Content-Type': 'application/json'}, body: JSON.stringify({enabled}),
            };
            const response = await fetch(`/api/mobile/push/rooms/${encodeURIComponent(roomId)}/mute`, options);
            if (!response.ok) throw new Error();
            muted.checked = (await response.json()).enabled;
            pushStatus.textContent = '';
        } catch (error) {
            if (enabled !== undefined) muted.checked = !enabled;
            pushStatus.textContent = '채팅방 알림 설정을 확인하지 못했습니다.';
        } finally {
            muted.disabled = false;
        }
    }
})();
