(() => {
    const filter = document.getElementById('room-filter');
    const rows = document.querySelectorAll('[data-room-code]');
    const message = document.querySelector('.directory-empty p');

    function filterRooms() {
        const query = filter.value.trim().toLocaleLowerCase();
        for (const row of rows) {
            const name = (row.querySelector('.chatname').textContent + ' ' + (row.dataset?.participants || '')).toLocaleLowerCase();
            // The organizer owns the hidden state of archived conversations.
            row.classList.toggle('filtered-out', !name.includes(query));
        }
        message.textContent = query ? '검색 결과가 없어요.' : '표시할 채팅방이 없어요.';
    }

    if (filter) {
        const read = StudyClient.latestRead();
        let timer, nextRead = 0;
        const refresh = async () => {
            if (document.hidden) return;
            nextRead = Date.now() + 2000;
            const signal = read.start();
            try {
                const data = await StudyClient.getJson('/api/chat/rooms', {cache: 'no-store', redirect: 'error', signal});
                if (signal.aborted) return;
                const rooms = new Map(data.list.map(room => [room.roomId, room]));
                // A change in our own memberships needs fresh room links and organizer settings.
                if (rooms.size !== rows.length || [...rows].some(row => !rooms.has(row.dataset.roomCode))) {
                    window.location.reload();
                    return;
                }
                for (const row of rows) {
                    const room = rooms.get(row.dataset.roomCode);
                    // Only replace the title. The organizer owns its pinned prefix and archive state.
                    row.querySelector('.chatname span').textContent = room.name;
                    const count = row.querySelector('.chat-room-size');
                    count.hidden = !room.showParticipantCount;
                    count.textContent = count.hidden ? '' : room.participantCount + '명';
                    row.dataset.participants = [room.groupName, ...room.participants.map(peer => peer.name)]
                        .filter(Boolean).join(' ');
                    row.querySelector('.chat-last-message').textContent = room.lastMessage || '';
                    const unread = room.unreadCount;
                    row.querySelector('.chat-room-list-item').classList.toggle('has-unread', unread > 0);
                    const badge = row.querySelector('.chat-unread-badge');
                    badge.hidden = !(unread > 0);
                    badge.textContent = badge.hidden ? '' : unread > 99 ? '99+' : String(unread);
                }
                filterRooms();
            } catch { /* Keep the rendered directory available offline. */ }
            finally { read.finish(signal); }
        };
        function queueRefresh() {
            window.clearTimeout(timer);
            if (!document.hidden) timer = window.setTimeout(refresh, Math.max(150, nextRead - Date.now()));
        }
        filter.addEventListener('input', filterRooms);
        document.addEventListener('visibilitychange', queueRefresh);
        window.addEventListener('focus', queueRefresh);
        window.addEventListener('pagehide', () => {
            window.clearTimeout(timer);
            read.cancel();
        });
        window.addEventListener('pageshow', event => {
            filterRooms();
            if (event.persisted) queueRefresh();
        });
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
        button.disabled = true;
        status.textContent = '채팅방을 만들고 있어요.';
        try {
            const room = await StudyClient.json('/api/chat/createRoom?name=' + encodeURIComponent(name),
                {method: 'POST', redirect: 'error'});
            openRoom(room.roomId);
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
