(() => {
    const filter = document.getElementById('room-filter');
    const rows = document.querySelectorAll('[data-room-code]');
    const message = document.querySelector('.directory-empty p');

    function filterByParticipant() {
        const query = filter.value.trim().toLocaleLowerCase();
        for (const row of rows) {
            const name = (row.querySelector('.chatname').textContent + ' ' + (row.dataset?.participants || '')).toLocaleLowerCase();
            // The organizer owns the hidden state of archived conversations.
            row.classList.toggle('filtered-out', !name.includes(query));
        }
        message.textContent = query ? '검색 결과가 없어요.' : '표시할 채팅방이 없어요.';
    }

    if (filter) {
        filter.addEventListener('input', filterByParticipant);
        window.addEventListener('pageshow', filterByParticipant);
    }

    const create = document.getElementById('create-chat-room');
    const join = document.getElementById('join-chat-room');
    const status = document.getElementById('chat-room-action-status');
    const validCode = /^[a-zA-Z0-9_-]{1,128}$/;
    function openRoom(code) {
        if (typeof code !== 'string' || !validCode.test(code)) {
            status.textContent = '초대 링크 또는 방 코드를 확인해 주세요.';
            return;
        }
        window.location.assign('/chat/chatRoom?roomId=' + encodeURIComponent(code));
    }
    create.addEventListener('submit', async event => {
        event.preventDefault();
        const name = create.elements.roomName.value.trim();
        const button = create.querySelector('button');
        if (button.disabled) return;
        if (!name) {
            status.textContent = '채팅방 이름을 입력해 주세요.';
            return;
        }
        button.disabled = true;
        status.textContent = '채팅방을 만들고 있어요.';
        try {
            const response = await fetch('/api/chat/createRoom?name=' + encodeURIComponent(name),
                {method: 'POST', redirect: 'error'});
            if (!response.ok) throw new Error();
            openRoom((await response.json()).roomId);
        } catch {
            status.textContent = '채팅방을 만들지 못했어요. 목록을 확인한 뒤 다시 시도해 주세요.';
        } finally { button.disabled = false; }
    });
    join.addEventListener('submit', event => {
        event.preventDefault();
        const value = join.elements.invite.value.trim();
        if (validCode.test(value)) return openRoom(value);
        try {
            const url = new URL(value);
            if (url.origin === window.location.origin && url.pathname === '/chat/chatRoom') {
                return openRoom(url.searchParams.get('roomId'));
            }
        } catch { /* Invalid invite. */ }
        status.textContent = '이 사이트의 채팅방 초대 링크 또는 방 코드를 입력해 주세요.';
    });
})();
