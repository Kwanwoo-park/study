(async () => {
    const list = document.querySelectorAll('[data-room-code]');
    const link = document.getElementById('chat-organize');
    if (!list.length && !link) return;
    try {
        const response = await fetch('/api/organizer/rooms', {cache:'no-store'});
        if (!response.ok) return;
        const rooms = new Map((await response.json()).map(room => [room.roomId, room]));
        if (link) {
            const room = rooms.get(document.getElementById('room').value);
            if (room?.notice) {
                const notice = document.createElement('button');
                notice.type = 'button';
                notice.className = 'btn btn-sm btn-link text-truncate';
                notice.style.maxWidth = '42vw';
                notice.textContent = '공지 · ' + room.notice;
                notice.onclick = () => jumpToChatReference(room.noticeId);
                link.after(notice);
            }
        }
        const archived = new Set();
        const pinned = [];
        for (const el of list) {
            const setting = rooms.get(el.dataset.roomCode);
            if (setting?.placement === 'ARCHIVED') archived.add(el);
            if (setting?.placement === 'PINNED') {
                el.querySelector('.chatname')?.prepend('고정 · ');
                pinned.push(el);
            }
        }
        if (pinned.length) list[0].before(...pinned);
        const toggle = document.getElementById('room-archive');
        if (toggle && archived.size) {
            function showArchived(enabled) {
                for (const el of list) el.hidden = archived.has(el) !== enabled;
                toggle.setAttribute('aria-pressed', String(enabled));
                toggle.classList.toggle('active', enabled);
            }
            showArchived(false);
            toggle.hidden = false;
            toggle.addEventListener('click', () => showArchived(toggle.getAttribute('aria-pressed') !== 'true'));
        }
    } catch { /* Keep the ordinary chat directory available offline. */ }
})();