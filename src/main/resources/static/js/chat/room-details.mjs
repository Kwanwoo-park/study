import {bindRoomTitles} from './room-titles.mjs';

export function bindRoomDetails(window, api, tools) {
    const {document, StudyUI} = window;
    const {room} = api;
    const get = name => document.getElementById(`chat-details-${name}`);
    const overlay = get('overlay');
    const panel = get('panel');
    const opener = get('open');
    const calls = ['audio-call-start', 'video-call-start'].map(id => document.getElementById(id));
    const members = get('members');
    const gallery = get('images');
    const membersStatus = get('members-status');
    const imagesStatus = get('images-status');
    const more = get('more');
    const update = get('update');
    let opened = false;
    let hideTimer = null;
    const membersRequest = window.StudyClient.latestRead();
    const imagesRequest = window.StudyClient.latestRead();
    const titles = bindRoomTitles(get, api, (data, saved) => {
        membersRequest.cancel();
        renderMembers(data, saved);
    });
    let membersTimer;
    let photos = [];
    let nextCursor = null;
    let galleryPreview = false;
    const excludedMessages = new Set();
    const invite = document.getElementById('room-invite-link');
    if (invite) {
        invite.value = window.location.origin + '/chat/chatRoom?roomId=' + encodeURIComponent(room);
        document.getElementById('room-invite-copy').onclick = async () => {
            const result = document.getElementById('room-invite-status');
            try {
                await window.navigator.clipboard.writeText(invite.value);
                result.textContent = '초대 링크를 복사했어요.';
            } catch {
                invite.select();
                result.textContent = '선택된 링크를 복사해 주세요.';
            }
        };
    }

    const label = (text, className) => StudyUI.el('span', {class: className}, text);

    function safeImageUrl(value) {
        if (!value) return null;
        try {
            const url = new URL(value, window.location.origin);
            return ['https:', 'http:'].includes(url.protocol) && !url.username && !url.password ? url.href : null;
        } catch (_) { return null; }
    }

    function status(element, message, error = false) {
        element.textContent = message;
        element.classList.toggle('error', error);
    }

    function closePreview() {
        if (galleryPreview) window.closeChatImageModal();
        galleryPreview = false;
    }

    function clearDetails() {
        closePreview();
        // The same read updates the conversation header after the panel closes.
        titles.clear();
        imagesRequest.cancel();
        photos = [];
        nextCursor = null;
        members.replaceChildren();
        gallery.replaceChildren();
    }

    function accessDenied(error) {
        if (![401, 403, 404].includes(error.status)) return;
        membersRequest.cancel();
        clearDetails();
        get('member-count').textContent = '';
        more.hidden = true;
        status(membersStatus, error.message, true);
        status(imagesStatus, error.message, true);
    }

    function renderMembers(data, saved) {
        const name = data.name || '채팅방';
        const size = document.getElementById('chat-room-size');
        document.getElementById('chat-room-title').textContent = name;
        size.hidden = !data.showParticipantCount;
        size.textContent = data.showParticipantCount ? `${data.participantCount}명` : '';
        for (const call of calls) call.hidden = data.participants.length < 2;
        if (!opened) return;
        titles.render(data, saved);
        get('room-name').textContent = name;
        members.replaceChildren();
        get('member-count').textContent = `(${data.participants.length}명)`;
        for (const member of data.participants) {
            const row = document.createElement('li');
            const link = document.createElement('a');
            link.className = 'chat-details-member';
            link.href = member.me
                ? `/member/detail?email=${encodeURIComponent(member.email)}`
                : `/member/search/detail?email=${encodeURIComponent(member.email)}&source=chat`;
            const avatar = label((member.name || '?').slice(0, 1), 'chat-details-avatar');
            const source = safeImageUrl(member.profile);
            if (source) {
                const image = document.createElement('img');
                image.src = source;
                image.alt = '';
                image.loading = 'lazy';
                image.addEventListener('error', () => image.remove());
                avatar.append(image);
            }
            link.append(avatar, label(member.name || '알 수 없는 회원', 'chat-details-member-name'));
            if (member.me) link.append(label('나', 'chat-details-me'));
            row.append(link);
            members.append(row);
        }
        status(membersStatus, data.participants.length ? '' : '참여자가 없습니다.');
    }

    // The account event and the room's enter/leave message describe the same change.
    function refreshMembers() {
        window.clearTimeout(membersTimer);
        membersTimer = window.setTimeout(loadMembers, 100);
    }

    async function loadMembers() {
        window.clearTimeout(membersTimer);
        const signal = membersRequest.start();
        if (opened) status(membersStatus, '참여자를 불러오는 중입니다…');
        try {
            const data = await api.read('/details', signal);
            if (!signal.aborted) renderMembers(data);
        } catch (error) {
            if (!opened || signal.aborted || error.name === 'AbortError') return;
            accessDenied(error);
            status(membersStatus, error.message, true);
        } finally {
            membersRequest.finish(signal);
        }
    }

    function renderPhotos() {
        gallery.replaceChildren();
        for (const photo of photos) {
            const button = document.createElement('button');
            button.type = 'button';
            button.className = 'chat-details-photo';
            const label = `${photo.senderName || '알 수 없는 회원'} · ${(photo.sentAt || '').replace('T', ' ')}`;
            button.title = label;
            button.setAttribute('aria-label', `${label} 사진 확대`);
            const image = document.createElement('img');
            image.src = photo.imgSrc;
            image.alt = '채팅방에서 주고받은 사진';
            image.loading = 'lazy';
            image.decoding = 'async';
            image.addEventListener('error', () => {
                button.textContent = '사진을 불러올 수 없습니다';
                button.disabled = true;
            });
            button.append(image);
            button.addEventListener('click', () => {
                const index = photos.findIndex(item => item.id === photo.id);
                if (index < 0) return;
                galleryPreview = true;
                window.openChatImageModal(photos.map(item => item.imgSrc), index);
            });
            gallery.append(button);
        }
        more.hidden = !nextCursor;
        status(imagesStatus, photos.length ? `${photos.length}장 불러옴` : '주고받은 사진이 없습니다.');
    }

    async function loadPhotos(reset = false) {
        if (imagesRequest.active && !reset) return;
        if (reset) {
            photos = [];
            nextCursor = null;
            gallery.replaceChildren();
            more.hidden = true;
        }
        const signal = imagesRequest.start();
        status(imagesStatus, '사진을 불러오는 중입니다…');
        more.disabled = true;
        const requestedCursor = nextCursor;
        try {
            const data = await api.read(`/images${requestedCursor ? `?cursor=${encodeURIComponent(requestedCursor)}` : ''}`, signal);
            if (!opened || signal.aborted) return;
            const known = new Set(photos.map(photo => photo.id));
            for (const photo of data.images) {
                const source = safeImageUrl(photo.imgSrc);
                if (source && !known.has(photo.id) && !excludedMessages.has(photo.messageId)) {
                    photos.push({...photo, imgSrc: source});
                    known.add(photo.id);
                }
            }
            nextCursor = data.nextCursor;
            renderPhotos();
        } catch (error) {
            if (!opened || signal.aborted || error.name === 'AbortError') return;
            accessDenied(error);
            status(imagesStatus, error.message, true);
        } finally {
            imagesRequest.finish(signal);
            if (!signal.aborted) more.disabled = false;
        }
    }

    function refresh() {
        if (!opened) return;
        closePreview();
        update.hidden = true;
        loadMembers();
        loadPhotos(true);
        tools.refresh();
    }

    function open() {
        if (opened) return;
        window.clearTimeout(hideTimer);
        opened = true;
        overlay.hidden = false;
        overlay.inert = false;
        panel.getBoundingClientRect();
        overlay.classList.add('is-open');
        document.body.classList.add('chat-details-open');
        opener.setAttribute('aria-expanded', 'true');
        get('close').focus();
        refresh();
    }

    function close() {
        if (!opened) return;
        opened = false;
        tools.close();
        clearDetails();
        overlay.classList.remove('is-open');
        overlay.inert = true;
        document.body.classList.remove('chat-details-open');
        opener.setAttribute('aria-expanded', 'false');
        opener.focus();
        hideTimer = window.setTimeout(() => { overlay.hidden = true; }, 210);
    }

    function imagePreviewOpen() {
        const modal = document.getElementById('chatImageModal');
        return !modal.classList.contains('is-hidden');
    }

    opener.addEventListener('click', open);
    for (const call of calls) call.addEventListener('click', close, {capture: true});
    get('close').addEventListener('click', close);
    get('backdrop').addEventListener('click', close);
    get('refresh').addEventListener('click', refresh);
    more.addEventListener('click', () => loadPhotos());
    document.addEventListener('keydown', event => {
        if (!opened || event.defaultPrevented || imagePreviewOpen()) return;
        if (event.key === 'Escape') {
            event.preventDefault();
            close();
        } else if (event.key === 'Tab') {
            const focusable = Array.from(panel.querySelectorAll('button:enabled, a[href], summary, input:enabled, textarea:enabled, select:enabled'))
                .filter(item => !item.hidden && item.getClientRects().length);
            const first = focusable[0];
            const last = focusable[focusable.length - 1];
            if (event.shiftKey && (document.activeElement === first || document.activeElement === panel)) {
                event.preventDefault();
                last.focus();
            } else if (!event.shiftKey && document.activeElement === last) {
                event.preventDefault();
                first.focus();
            }
        }
    });
    document.addEventListener('focusin', event => {
        if (opened && !imagePreviewOpen() && !panel.contains(event.target)) get('close').focus();
    });
    window.addEventListener('chat:image-preview-closed', () => {
        galleryPreview = false;
        if (opened && !panel.contains(document.activeElement)) get('close').focus();
    });
    window.addEventListener('chat:room-details-change', event => {
        const change = event.detail || {};
        if (change.roomId && change.roomId !== room) return;
        if (change.action === 'DELETED_FOR_ALL' || change.action === 'DELETED_FOR_ME') {
            excludedMessages.add(change.id);
            if (opened) {
                closePreview();
                photos = photos.filter(photo => !excludedMessages.has(photo.messageId));
                renderPhotos();
            }
        } else if (change.type === 'ENTER' || change.type === 'QUIT') {
            refreshMembers();
        } else if (opened && change.type === 'IMAGE') {
            update.textContent = '채팅방에 변경 사항이 있습니다. 새로고침하면 최신 내역을 볼 수 있습니다.';
            update.hidden = false;
        }
    });
    window.addEventListener('pagehide', () => {
        window.clearTimeout(membersTimer);
        membersRequest.cancel();
        close();
    });
    window.addEventListener('pageshow', event => {
        if (event.persisted) refreshMembers();
    });
    return refreshMembers;
}
