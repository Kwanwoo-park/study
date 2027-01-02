(async () => {
    const list = document.querySelectorAll('[data-room-code]');
    const notice = document.getElementById('chat-room-notice');
    if (!list.length && !notice) return;
    try {
        const items = await StudyClient.getJson('/api/organizer/rooms', {cache: 'no-store'});
        const rooms = new Map(items.map(room => [room.roomId, room]));
        if (notice) {
            const room = rooms.get(document.getElementById('room').value);
            if (room?.notice) {
                notice.textContent = '공지 · ' + room.notice;
                notice.title = room.notice;
                notice.onclick = () => jumpToChatReference(room.noticeId);
                notice.hidden = false;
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
            const back = document.getElementById('room-archive-back');
            function showArchived(enabled) {
                for (const el of list) el.hidden = archived.has(el) !== enabled;
                if (back) back.hidden = !enabled;
                toggle.setAttribute('aria-pressed', String(enabled));
                toggle.classList.toggle('active', enabled);
            }
            showArchived(false);
            toggle.hidden = false;
            back?.addEventListener('click', () => showArchived(false));
            toggle.addEventListener('click', () => showArchived(toggle.getAttribute('aria-pressed') !== 'true'));
        }
    } catch { /* Keep the ordinary chat directory available offline. */ }
})();
