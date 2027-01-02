// Keep the original text and offsets for inline links, quotes and editing.
function* chatWebLinks(message) {
    const closing = {')': '(', ']': '[', '}': '{'};
    const punctuation = /[.,;:!?…。！？，、]+$/u;
    for (const {index, 0: match} of message.matchAll(/(?:https?:\/\/|www\.)[^\s<>"'“”‘’「」『』【】]+/gi)) {
        if (index && !/[\s([{<"'“‘「『【]/.test(message[index - 1])) continue;
        if (/[\\\x00-\x1f\x7f\u202a-\u202e\u2066-\u2069]/.test(match)) continue;
        let label = match.replace(punctuation, '');
        // Keep balanced parentheses in paths such as /wiki/Java_(language).
        while (closing[label.at(-1)]) {
            const end = label.at(-1);
            if (label.split(end).length <= label.split(closing[end]).length) break;
            label = label.slice(0, -1).replace(punctuation, '');
        }
        const address = /^www\./i.test(label) ? 'https://' + label : label;
        const authority = /^https?:\/\/([^/?#]+)/i.exec(address)?.[1];
        if (!authority || authority.includes('@')) continue;
        let url;
        try { url = new URL(address); } catch { continue; }
        if (!url.hostname) continue;
        yield {index, label, url};
    }
}

function createMessageView({roomId, email, isAdmin, previews, censoredMessage, openReference, getReadAt, getReadId = () => ''}) {
    const DELETE_FOR_ALL_LIMIT_MS = 30 * 60 * 1000;
    const EDIT_MESSAGE_LIMIT_MS = 24 * 60 * 60 * 1000;
    const messageTimeFormatter = new Intl.DateTimeFormat('ko-KR', {
        hour: '2-digit',
        minute: '2-digit',
    });
    const messageDateFormatter = new Intl.DateTimeFormat('ko-KR', {
        year: 'numeric',
        month: 'long',
        day: 'numeric',
        weekday: 'short',
    });

    function createRow(data, images) {
        const row = document.createElement('li');
        const area = document.createElement('span');
        const date = getMessageDate(data);
        applyMessageDirection(row, area, data, date);
        if (data.edited && data.updateTime) row.dataset.editTime = data.updateTime;
        if (data.status === 'DELETED_FOR_ALL') {
            renderDeletedMessage(row, area, data);
        } else {
            const profile = document.createElement('img');
            profile.src = data.member.profile;
            profile.className = 'profile';
            const name = document.createElement('span');
            name.innerText = data.member.name;
            appendMessageHeader(area, profile, name, data);
            if (data.replyToId && window.ChatQuotes) area.append(window.ChatQuotes.quote(data.replyToId, openReference));
            appendChatMessageMain(area, data, window.chatImagePreview.normalizeSources(images));
            if (data.edited) showEditedIndicator(area, data);
            appendMessageTime(area, date);
        }
        row.append(area);
        return row;
    }

    function applyMessageDirection(messageLi, messageArea, data, date) {
        const directionClass = isMine(data) ? 'mine' : 'other';

        messageLi.className = "list-group-item chat-message-row " + directionClass;
        messageLi.dataset.messageDate = getMessageDateKey(date);
        messageLi.dataset.messageTime = date.toISOString();
        messageLi.dataset.messageOrder = data.registerTime;
        messageLi.dataset.mine = String(isMine(data));
        messageLi.dataset.messageId = data.id || '';
        messageLi.dataset.messageType = data.type || '';
        messageLi.dataset.messageAuthor = data.member?.name || '';
        messageLi.id = data.id ? 'chat-message-' + data.id : '';
        messageArea.className = "chat-message-content";
    }

    function isMine(data) {
        const senderEmail = data.member?.email || data.email;

        return senderEmail == email;
    }

    function appendChatImageCount(container, imageSources) {
        if (imageSources.length <= 1) return;

        const count = document.createElement('span');

        count.className = 'chat-image-count';
        count.innerText = `1 / ${imageSources.length}`;
        container.append(count);
    }

    function appendMessageHeader(messageArea, profile, name, data) {
        const header = document.createElement('span');

        header.className = "chat-message-header";
        if (!isMine(data) && data.member && data.member.email) {
            const memberLink = document.createElement('a');

            memberLink.className = 'chat-message-member-link';
            memberLink.href = `/member/search/detail?email=${encodeURIComponent(data.member.email)}&source=chat`;
            memberLink.setAttribute('aria-label', `${data.member.name || '상대방'} 회원 상세 보기`);
            memberLink.append(profile, name);
            header.append(memberLink);
        } else {
            header.append(profile, name);
        }
        messageArea.append(header);
    }

    function appendChatMessageMain(messageArea, data, imageSources) {
        const main = document.createElement('div');

        main.className = 'chat-message-main';
        appendChatMessageBody(main, data, imageSources);
        appendMessageActions(main, data);
        messageArea.append(main);
    }

    function appendChatMessageBody(messageMain, data, imageSources) {
        const body = document.createElement('div');
        body.className = 'chat-message-body';

        if (data.type === 'CALL') {
            body.append(callCard(data));
        } else if (data.sharedBoardId && data.type === 'TALK' && previews) {
            body.append(previews.card(data.sharedBoardId));
        } else if (data.type === 'IMAGE' && imageSources.length > 0) {
            const image = document.createElement('img');
            image.src = imageSources[0];
            image.id = 'img' + data.id;
            image.className = 'chatimg';
            window.chatImagePreview.configureThumbnail(image, imageSources, 0);
            preloadAdjacentImages(imageSources, 0);

            body.append(image);
            appendChatImageCount(body, imageSources);
        } else {
            const text = document.createElement('pre');
            body.append(text);
            renderMessageText(text, data, data.type);
        }

        messageMain.append(body);
    }

    function displayText(data) {
        const text = data.message || '';
        return data.type === 'CALL' && !isMine(data) ? text.replace(/ · 응답 없음$/, ' · 부재중') : text;
    }

    function callCard(data) {
        const [title, detail] = displayText(data).split(' · ');
        const card = document.createElement('div');
        card.className = 'chat-call-card';
        card.dataset.unanswered = String(detail === '응답 없음' || detail === '부재중');

        const svg = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
        svg.setAttribute('viewBox', '0 0 24 24');
        svg.setAttribute('aria-hidden', 'true');
        const path = document.createElementNS(svg.namespaceURI, 'path');
        path.setAttribute('d', title === '영상 통화'
            ? 'M4 5h10a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2z M16 10l6-4v12l-6-4z'
            : 'M4 3h4l2 5-3 2a16 16 0 0 0 7 7l2-3 5 2v4a1 1 0 0 1-1 1A17 17 0 0 1 3 4a1 1 0 0 1 1-1z');
        svg.append(path);

        const label = document.createElement('strong');
        label.textContent = title || '통화 기록';
        const summary = document.createElement('small');
        summary.textContent = detail || '';
        card.append(svg, label, summary);
        return card;
    }

    function renderMessageText(text, data, type) {
        const message = data.message || '';
        text.className = 'chat-message-text';
        text.replaceChildren();
        delete text.dataset.original;
        if (type !== 'TALK' || isCensoredMessage(data)) {
            text.textContent = message;
            return;
        }

        const share = /^▶ (.{1,120})\n\/recommendation\?id=(\d{1,10})&t=(\d{1,7})$/.exec(message);
        const video = share && Number(share[2]) > 0 && Number(share[2]) <= 2147483647 && Number(share[3]) < 3600000;
        if (video || message === '옥상 놀이터에 초대합니다.\n/playground') {
            const link = document.createElement('a');
            text.dataset.original = message;
            text.classList.add('chat-link-only');
            if (video) {
                link.href = '/recommendation?id='+share[2]+'&t='+share[3];
                link.textContent = '▶ '+share[1]+' · '+Math.floor(share[3]/60)+':'+String(share[3]%60).padStart(2,'0');
                previews?.cover(share[2], link);
            } else {
                link.href = '/playground';
                link.textContent = '옥상 놀이터에 초대합니다 · 입장하기';
            }
            text.append(link);
            return;
        }

        let offset = 0;
        for (const {index, label, url} of chatWebLinks(message)) {
            // Keep the one preview outside the text used by replies and the edit prompt.
            if (!offset && data.id && previews?.web) text.parentElement.append(previews.web(data.id, url));
            const link = document.createElement('a');
            link.href = url.href;
            link.target = '_self';
            link.rel = 'noreferrer';
            if (message.trim() === label) {
                text.classList.add('chat-link-only');
                link.textContent = message;
                text.append(link);
                return;
            }
            link.textContent = label;
            text.append(message.slice(offset, index), link);
            offset = index + label.length;
        }
        text.append(message.slice(offset));
    }

    function showEditedIndicator(area, data) {
        let indicator = area.querySelector('.chat-message-edited');
        if (!indicator) {
            indicator = document.createElement('span');
            indicator.className = 'chat-message-edited';
            area.insertBefore(indicator, area.querySelector('.chat-message-time'));
        }
        indicator.innerText = data.editedByAdmin ? '관리자에 의해 수정됨' : '수정됨';
    }

    function appendMessageActions(messageArea, data) {
        if (!data || !data.id || (data.type !== 'TALK' && data.type !== 'IMAGE')) return;

        const actions = document.createElement('div');
        const toggle = document.createElement('button');
        const menu = messageMenu(data);

        actions.className = 'chat-message-actions';
        toggle.type = 'button';
        toggle.className = 'chat-message-actions-toggle';
        toggle.setAttribute('aria-label', '메시지 메뉴 열기');
        toggle.setAttribute('aria-expanded', 'false');
        toggle.innerText = '⋮';
        toggle.addEventListener('click', (event) => {
            event.stopPropagation();
            const shouldOpen = !actions.classList.contains('open');
            closeMenus();
            actions.classList.toggle('open', shouldOpen);
            toggle.setAttribute('aria-expanded', String(shouldOpen));
        });
        menu.addEventListener('click', (event) => event.stopPropagation());

        actions.append(toggle, menu);
        messageArea.append(actions);
    }

    function messageMenu(data) {
        const menu = document.createElement('div');
        const mine = isMine(data);
        menu.className = 'chat-message-actions-menu';
        if (window.studyReactions) menu.append(createActionButton('반응 · 저장 · 고정', () => window.studyReactions('chat', data.id)));
        if (window.ChatQuotes) menu.append(createActionButton('답장', () => window.ChatQuotes.select(data.id)));
        menu.append(createActionButton('할 일로 저장', () => {
            const source = new URLSearchParams({roomId, messageId: data.id});
            window.location.href = `/todo?${source}`;
        }));

        if (canEditMessage(data)) {
            menu.append(createActionButton('수정', () => editChatMessage(data.id)));
        }

        if (!mine) {
            menu.append(createActionButton('신고', () => {
                window.location.href = `/report?targetType=CHAT_MESSAGE&targetId=${encodeURIComponent(data.id)}&roomId=${encodeURIComponent(roomId)}`;
            }));
        }

        menu.append(createActionButton('나만 삭제', () => deleteChatMessage(data.id, 'ME')));

        if (isAdmin || (mine && withinLimit(data, DELETE_FOR_ALL_LIMIT_MS))) {
            menu.append(createActionButton('모두에게 삭제', () => deleteChatMessage(data.id, 'ALL'), 'danger'));
        }
        return menu;
    }

    function withinLimit(data, limit) {
        if (!data?.registerTime) return false;
        const elapsed = Date.now() - new Date(data.registerTime).getTime();
        return elapsed >= 0 && elapsed < limit;
    }

    function canEditMessage(data) {
        return data.type === 'TALK'
            && (isAdmin || isMine(data))
            && !data.sharedBoardId
            && !isCensoredMessage(data)
            && withinLimit(data, EDIT_MESSAGE_LIMIT_MS);
    }

    function isCensoredMessage(data) {
        return Boolean(data && (data.censored || data.message === censoredMessage));
    }

    function createActionButton(label, handler, variant) {
        const button = document.createElement('button');
        button.type = 'button';
        button.innerText = label;
        if (variant) button.classList.add(variant);
        button.addEventListener('click', () => {
            closeMenus();
            handler();
        });
        return button;
    }

    function closeMenus() {
        document.querySelectorAll('.chat-message-actions.open').forEach(actions => {
            actions.classList.remove('open');
            const toggle = actions.querySelector('.chat-message-actions-toggle');
            if (toggle) toggle.setAttribute('aria-expanded', 'false');
        });
    }

    async function editChatMessage(messageId) {
        const row = document.getElementById('chat-message-' + messageId);
        const messageText = row?.querySelector('.chat-message-text');
        if (!messageText) return;

        const editedMessage = window.prompt('수정할 메시지를 입력해 주세요.', messageText.dataset.original ?? messageText.textContent);
        if (editedMessage === null) return;
        if (!editedMessage.trim()) {
            alert('메시지를 입력해 주세요.');
            return;
        }

        try {
            const response = await StudyClient.request(`/api/chat/message/${encodeURIComponent(messageId)}`, {
                method: 'PATCH',
                jsonBody: {message: editedMessage.trim()},
                credentials: 'include',
            });
            const json = await response.json();
            if (!response.ok || !json.event) {
                alert(json.message || '메시지 수정에 실패했습니다.');
                return;
            }
            applyEvent(json.event);
        } catch (error) {
            alert('메시지 수정에 실패했습니다.');
        }
    }

    async function deleteChatMessage(messageId, scope) {
        if (scope === 'ALL' && !isAdmin) {
            const row = document.getElementById('chat-message-' + messageId);
            const sentAt = row && row.dataset.messageTime
                ? new Date(row.dataset.messageTime).getTime()
                : Number.NaN;

            if (!Number.isNaN(sentAt) && Date.now() - sentAt >= DELETE_FOR_ALL_LIMIT_MS) {
                alert('전송 후 30분이 지난 메시지는 모두에게 삭제할 수 없습니다.');
                return;
            }
        }

        const confirmation = scope === 'ALL'
            ? '이 메시지를 모두에게서 삭제할까요?'
            : '이 메시지를 나에게만 보이지 않게 할까요?';
        if (!window.confirm(confirmation)) return;

        try {
            const url = '/api/chat/message/' + encodeURIComponent(messageId) + '?scope=' + encodeURIComponent(scope);
            const response = await StudyClient.request(url, {method: 'DELETE', credentials: 'include'});
            const json = await response.json();
            if (!response.ok) {
                alert(json.message || '메시지 삭제에 실패했습니다.');
                return;
            }
            if (scope === 'ME') applyEvent({id: messageId, action: 'HIDDEN'});
            else if (json.event) applyEvent(json.event);
        } catch {
            alert('메시지 삭제에 실패했습니다.');
        }
    }

    function applyEvent(event) {
        if (!event || !event.id) return;

        if (event.action === 'HIDDEN') {
            window.ChatQuotes?.invalidate(event.id);
            removeChatMessageRow(event.id);
            window.dispatchEvent(new CustomEvent('chat:room-details-change', {
                detail: {roomId, id: event.id, action: 'DELETED_FOR_ME'}
            }));
            return;
        }

        if (event.action === 'DELETED_FOR_ALL') {
            window.ChatQuotes?.invalidate(event.id);
            window.dispatchEvent(new CustomEvent('chat:room-details-change', {detail: event}));
            const row = document.getElementById('chat-message-' + event.id);
            const messageArea = row ? row.querySelector('.chat-message-content') : null;
            if (row && messageArea) {
                renderDeletedMessage(row, messageArea, event);
                refresh();
            }
            return;
        }

        if (event.action !== 'UPDATED') return;

        const row = document.getElementById('chat-message-' + event.id);
        if (!row) return;

        const messageText = row.querySelector('pre.chat-message-text');
        if (!messageText) return;
        if (event.updateTime && row.dataset.editTime > event.updateTime) return;
        if (event.updateTime) row.dataset.editTime = event.updateTime;

        // The edit response and the room broadcast can deliver the same change.
        const card = row.querySelector('.chat-web-card');
        if (!card || messageText.textContent !== event.message || isCensoredMessage(event)) {
            card?.remove();
            renderMessageText(messageText, event, row.dataset.messageType);
        }
        window.dispatchEvent(new CustomEvent('chat:room-details-change', {detail: event}));
        window.ChatQuotes?.refresh();

        const messageArea = row.querySelector('.chat-message-content');
        if (messageArea) showEditedIndicator(messageArea, event);
    }

    function renderDeletedMessage(row, messageArea, data) {
        const deletedText = document.createElement('span');

        row.classList.add('deleted');
        deletedText.className = 'chat-message-deleted-text';
        deletedText.innerText = data.deletedByAdmin
            ? '관리자에 의해 삭제된 메시지입니다'
            : '삭제된 메시지입니다';
        messageArea.replaceChildren(deletedText);
    }

    function removeChatMessageRow(messageId) {
        const row = document.getElementById('chat-message-' + messageId);
        if (!row) return;

        row.remove();
        refresh();
    }

    function appendMessageTime(messageArea, date) {
        const time = document.createElement('span');

        time.className = "chat-message-time";
        time.dataset.minute = Math.floor(date.getTime() / 60_000);
        time.innerText = messageTimeFormatter.format(date);
        messageArea.append(time);
    }

    function refresh() {
        window.ChatQuotes?.refresh();
        const msgArea = document.querySelector('.list-group-flush');
        msgArea.querySelectorAll('.chat-date-separator').forEach(separator => separator.remove());

        const times = msgArea.querySelectorAll('.chat-message-time');
        times.forEach((time, index) => {
            const hide = time.dataset.minute === times[index + 1]?.dataset.minute;
            if (time.hidden !== hide) time.hidden = hide;
        });

        let previousDate = '';
        msgArea.querySelectorAll('.chat-message-row').forEach(messageRow => {
            const dateKey = messageRow.dataset.messageDate;
            if (!dateKey || dateKey === previousDate) {
                return;
            }

            const separator = document.createElement('li');
            separator.className = "chat-date-separator";
            separator.innerText = formatMessageDate(dateKey);
            msgArea.insertBefore(separator, messageRow);
            previousDate = dateKey;
        });

        refreshReadBoundary();
    }

    function refreshReadBoundary() {
        const msgArea = document.querySelector('.list-group-flush');
        msgArea.querySelectorAll('.chat-read-boundary').forEach(separator => separator.remove());

        const lastKnownReadAt = getReadAt();
        if (!lastKnownReadAt) {
            return;
        }

        const readAt = new Date(lastKnownReadAt);
        if (Number.isNaN(readAt.getTime())) {
            return;
        }

        const firstUnreadMessage = Array.from(msgArea.querySelectorAll('.chat-message-row'))
            .find(messageRow => {
                const messageTime = new Date(messageRow.dataset.messageTime);

                return messageRow.dataset.mine !== 'true'
                    && !Number.isNaN(messageTime.getTime())
                    && (messageTime > readAt || (getReadId() && +messageTime === +readAt
                        && messageRow.dataset.messageId > getReadId()));
            });

        if (!firstUnreadMessage) {
            return;
        }

        const separator = document.createElement('li');
        separator.className = "chat-read-boundary";
        separator.innerText = "여기까지 읽었습니다";
        msgArea.insertBefore(separator, firstUnreadMessage);
    }

    function getMessageDateKey(date) {
        const year = date.getFullYear();
        const month = String(date.getMonth() + 1).padStart(2, '0');
        const day = String(date.getDate()).padStart(2, '0');

        return `${year}-${month}-${day}`;
    }

    function formatMessageDate(dateKey) {
        return messageDateFormatter.format(new Date(`${dateKey}T00:00:00`));
    }

    function getMessageDate(data) {
        const value = data && data.registerTime ? data.registerTime : new Date().toISOString();
        const date = new Date(value);

        if (Number.isNaN(date.getTime())) {
            return new Date();
        }

        return date;
    }

    return {createRow, isMine, displayText, applyEvent, refresh, closeMenus};
}
