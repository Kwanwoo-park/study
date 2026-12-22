(() => {
    const dialog = document.getElementById('board-share');
    const form = document.getElementById('board-share-form');
    const rooms = document.getElementById('board-share-room');
    const status = document.getElementById('board-share-status');
    const close = document.getElementById('board-share-close');
    const send = document.getElementById('board-share-send');
    const openRoom = document.getElementById('board-share-open');
    let draft = null;

    async function openPicker(boardId) {
        const current = {boardId};
        draft = current;
        rooms.replaceChildren(new Option('채팅방을 선택하세요', ''));
        rooms.disabled = true;
        close.disabled = false;
        send.disabled = true;
        send.hidden = false;
        openRoom.hidden = true;
        openRoom.removeAttribute('href');
        status.textContent = '채팅방을 불러오는 중입니다.';
        dialog.showModal();

        try {
            const response = await fetch('/api/chat/rooms', {cache: 'no-store'});
            const data = await response.json();
            if (draft !== current || !dialog.open) return;
            if (!response.ok || !Array.isArray(data.list)) throw new Error('채팅방을 불러오지 못했습니다.');
            for (const room of data.list) rooms.add(new Option(room.groupName || room.name, room.roomId));
            rooms.disabled = !data.list.length;
            status.textContent = data.list.length ? '' : '참여 중인 채팅방이 없습니다.';
            if (data.list.length) rooms.focus();
        } catch {
            if (draft === current && dialog.open) status.textContent = '채팅방을 불러오지 못했습니다. 잠시 후 다시 열어 주세요.';
        }
    }

    document.addEventListener('click', event => {
        const trigger = event.target.closest('[data-board-share]');
        if (trigger && !dialog.open) openPicker(trigger.dataset.boardShare);
    });
    close.addEventListener('click', () => dialog.close());
    window.addEventListener('pagehide', () => {
        if (dialog.open && !close.disabled) dialog.close();
    });
    dialog.addEventListener('cancel', event => {
        if (close.disabled) event.preventDefault();
    });
    rooms.addEventListener('change', () => {
        draft.messageId = null;
        send.disabled = !rooms.value;
        status.textContent = '';
    });
    form.addEventListener('submit', async event => {
        event.preventDefault();
        if (send.disabled || !rooms.value) return;
        const current = draft;
        const roomId = rooms.value;
        const name = rooms.selectedOptions[0].text;
        close.disabled = true;
        rooms.disabled = true;
        send.disabled = true;
        status.textContent = '공유하는 중입니다.';
        try {
            current.messageId ??= crypto.randomUUID();
            const response = await fetch('/api/chat/message/share-board', {
                method: 'POST',
                headers: {'Content-Type': 'application/json'},
                body: JSON.stringify({id: current.messageId, roomId, boardId: Number(current.boardId)})
            });
            const data = await response.json();
            if (!response.ok || data.id !== current.messageId) throw new Error(data.message || '게시글을 공유하지 못했습니다.');
            if (draft !== current || !dialog.open) return;
            status.textContent = name + ' 채팅방에 공유했습니다.';
            send.hidden = true;
            openRoom.href = '/chat/chatRoom?' + new URLSearchParams({roomId});
            openRoom.hidden = false;
            openRoom.focus();
        } catch (error) {
            if (draft !== current || !dialog.open) return;
            status.textContent = error instanceof TypeError || error instanceof SyntaxError
                ? '전송을 확인하지 못했습니다. 다시 시도해 주세요.' : error.message;
            rooms.disabled = false;
            send.disabled = false;
        } finally {
            if (draft === current) close.disabled = false;
        }
    });
})();
