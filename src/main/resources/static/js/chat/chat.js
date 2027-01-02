const roomId = document.querySelector("#room").value;
const email = document.querySelector("#email").value;
const isAdmin = document.querySelector("#isAdmin").value === 'true';
const flag = document.querySelector("#flag").value;

const newMessageNotice = document.getElementById('new-message-notice');
const callChatToggle = document.getElementById('audio-call-chat');
const CHAT_LIMIT = 10;
const MAX_PAGE_CHANGES = 100;
const pendingMessagePages = new Set();
const CENSORED_MESSAGE = '<부적절한 내용이 포함되어 검열되었습니다>';
const PRESENCE_INTERVAL_MS = 60 * 1000;
const container = document.querySelector(".container");
let nextCursor = 0;
let before = null;
let readTimer;
let lastReadId = '';
let loadingHistory = false;
let presenceTimer = null;
let lastKnownReadAt = '';
let lastReadMarkAt = 0;
let watchingLatest = false;
let followCallChat = false;
let client = null;
let reconnectTimer = null;
let reconnectAttempt = 0;
let pageLeaving = false;
let hasConnected = false;
let latestMessage = null;
let recoveringMessages = false;
let sentFrames = [];
let socketBlockedUntil = 0;

const messageView = createMessageView({
    roomId, email, isAdmin,
    previews: window.chatRoomTools?.previews,
    censoredMessage: CENSORED_MESSAGE,
    openReference: jumpToChatReference,
    getReadAt: () => lastKnownReadAt,
    getReadId: () => lastReadId,
});

const sender = createChatSender({
    roomId,
    censoredMessage: CENSORED_MESSAGE,
    connected: () => client?.connected,
    sendFrame: sendChatFrame,
    onReceipt: fnDraw,
    isMine: messageView.isMine,
});

newMessageNotice.addEventListener('click', () => {
    scrollToBottom();
    hideNewMessageNotice();
    markCurrentRoomRead();
});

document.addEventListener('click', messageView.closeMenus);

window.onload = async function() {
    if (!await roomMembership) return;
    await loadHistory();
    if (pageLeaving) return;
    activateChatPresence();
    presenceTimer = setInterval(refreshPresence, PRESENCE_INTERVAL_MS);
    const messageId = new URLSearchParams(window.location.search).get('messageId');
    if (messageId) jumpToChatReference(messageId);
    else markCurrentRoomRead();
}

window.addEventListener('pagehide', () => {
    pageLeaving = true;
    clearTimeout(reconnectTimer);
    reconnectTimer = null;
    sender.stopReceiptCheck();
    deactivateChatPresence();
});

window.addEventListener('pageshow', event => {
    if (!event.persisted) return;
    pageLeaving = false;
    if (!client || !client.connected) connectChatSocket();
    else recoverMessages(latestMessage?.id);
    sender.checkReceipt();
    activateChatPresence();
    presenceTimer = setInterval(refreshPresence, PRESENCE_INTERVAL_MS);
});

container.addEventListener('scroll', () => {
    if (container.scrollTop == 0) {
        loadHistory({previous: true});
    }

    followCallChat = isScrolledToBottom();
    if (followCallChat) hideNewMessageNotice();
    markCurrentRoomRead();
})

const hiddenMessages = new Set();
window.chatRoomTools?.observeChanges?.(applyAccountChange);
const roomMembership = prepareRoom();

function applyAccountChange(event, replay) {
    const id = event.id;
    if (event.action === 'RESET' || event.action === 'ROOM') {
        window.chatRoomTools?.refreshMembers();
        if (event.action === 'RESET') return loadHistory({reset: true});
        return;
    }
    if (event.action === 'LEFT' && event.mine) {
        window.location.replace('/chat/chatList');
        return;
    }
    if (!id) return;
    if (event.action === 'HIDDEN') {
        hiddenMessages.add(id);
        messageView.applyEvent(event);
    } else if (event.action === 'READ' && event.mine) {
        const time = document.getElementById('chat-message-' + id)?.dataset.messageTime;
        if (time && (!lastKnownReadAt || Date.parse(time) >= Date.parse(lastKnownReadAt))) {
            lastReadId = id;
            lastKnownReadAt = time;
            messageView.refresh();
        }
    } else if (event.action === 'REACTION') {
        window.refreshChatReactions?.(id);
    } else if (replay && event.action === 'DELETED_FOR_ALL') {
        applyRoomChange(event);
    } else if (replay && event.action === 'UPDATED' && document.getElementById('chat-message-' + id)) {
        return refreshEditedMessage(id);
    }
}

function messageReference(id, retryBurst = false) {
    return StudyClient.request(`/api/chat/message/${encodeURIComponent(id)}/reference?roomId=${encodeURIComponent(roomId)}`,
        {credentials: 'include', cache: 'no-store', retryBurst});
}

async function refreshEditedMessage(id) {
    const response = await messageReference(id, true);
    if (response.status === 404) return;
    if (!response.ok) throw new Error('수정된 메시지를 불러오지 못했습니다.');
    const {message} = await response.json();
    if (!hiddenMessages.has(id)) applyRoomChange({...message, action: 'UPDATED'});
}

function prepareRoom() {
    if (flag !== 'true') {
        connectChatSocket();
        return Promise.resolve(true);
    }
    return updateMembership('PUT').then(joined => {
        if (joined) {
            document.getElementById('audio-call-start').disabled = false;
            document.getElementById('video-call-start').disabled = false;
            connectChatSocket();
            window.chatRoomTools?.refreshMembers();
        }
        return joined;
    });
}

function connectChatSocket() {
    if (pageLeaving || reconnectTimer) return;
    const socket = new SockJS('/ws/chat');
    client = Stomp.over(socket);
    client.debug = function() {};
    client.heartbeat.outgoing = 10000;
    client.heartbeat.incoming = 10000;
    client.connect({}, onConnected, onError);
}

function onConnected() {
    window.StudyVersion?.check();
    const reconnecting = hasConnected;
    const lastSeenId = latestMessage?.id;
    hasConnected = true;
    reconnectAttempt = 0;
    reconnectTimer = null;
    client.subscribe("/sub/chat/room/" + roomId, onMessageReceived);
    window.chatRoomTools?.connect(client);
    client.subscribe('/user/queue/request-limit', frame => {
        const notice = JSON.parse(frame.body);
        socketBlockedUntil = Math.max(socketBlockedUntil, Date.now() + Number(notice.retryAfter) * 1000);
        if (notice.destination === '/api/audio/signal') {
            window.audioCallClient?.onRateLimit?.(notice.message);
        } else {
            sender.rateLimited(notice.message);
        }
    });

    if (window.audioCallClient) {
        window.audioCallClient.onStompConnected(client);
    }

    if (reconnecting || lastSeenId) {
        recoverMessages(lastSeenId);
        sender.checkReceipt();
    }
}

function onError(error) {
    console.error(error);
    if (window.audioCallClient) {
        window.audioCallClient.onStompDisconnected();
    }
    scheduleChatReconnect();
}

function scheduleChatReconnect() {
    if (pageLeaving || reconnectTimer) return;
    const delay = Math.min(30000, 1000 * Math.pow(2, reconnectAttempt));
    reconnectAttempt += 1;
    reconnectTimer = window.setTimeout(() => {
        reconnectTimer = null;
        connectChatSocket();
    }, delay);
}

function viewingLatestMessage() {
    return !document.hidden && document.body.dataset.callView !== 'full' && isScrolledToBottom();
}

function refreshPresence() {
    if (pageLeaving) return;
    activateChatPresence(viewingLatestMessage() ? latestMessage?.id : null);
}

function activateChatPresence(through) {
    watchingLatest = Boolean(through);
    const query = new URLSearchParams({roomId});
    if (through) query.set('through', through);
    StudyClient.request('/api/chat/presence/active?' + query, {
        method: 'POST',
        headers: {
            "Content-Type": "application/json; charset=utf-8",
        },
        credentials: "include",
    }).catch((error) => {
        console.error('채팅방 접속 상태 갱신 오류:', error);
    });
}

function deactivateChatPresence() {
    clearInterval(presenceTimer);
    clearTimeout(readTimer);

    const url = `/api/chat/presence/inactive?roomId=${encodeURIComponent(roomId)}`;
    StudyClient.request(url, {
        method: 'POST',
        credentials: "include",
        keepalive: true,
    }).catch((error) => {
        console.error('채팅방 접속 해제 오류:', error);
    });
}

function onMessageReceived(e) {
    const json = JSON.parse(e.body);

    if (json.action === 'POLL_UPDATED') {
        window.dispatchEvent(new Event('chat:polls-updated'));
        return;
    }
    if (json.action) {
        applyRoomChange(json);
        return;
    }

    fnDraw(json);
    window.dispatchEvent(new CustomEvent('chat:room-details-change', {detail: {roomId, type: json.type}}));
}

// The same ordering applies between two live changes and between a change and
// a history row. Deletion is final, and a late edit cannot roll back a newer one.
function shouldApplyMessageChange(change, previous) {
    if (!change || previous?.status === 'DELETED_FOR_ALL') return false;
    return change.status === 'DELETED_FOR_ALL' || !previous?.updateTime || !change.updateTime
        || change.updateTime >= previous.updateTime;
}

function pendingMessageChange(event) {
    if (event.action === 'DELETED_FOR_ALL') {
        return {status: 'DELETED_FOR_ALL', message: event.message ?? '', deletedByAdmin: event.deletedByAdmin};
    }
    if (event.action === 'UPDATED') {
        return {message: event.message, edited: true, editedByAdmin: event.editedByAdmin, updateTime: event.updateTime};
    }
}

function applyRoomChange(event) {
    if (event.id && pendingMessagePages.size) {
        const change = pendingMessageChange(event);
        for (const changes of pendingMessagePages) {
            if (changes.size > MAX_PAGE_CHANGES) continue;
            if (shouldApplyMessageChange(change, changes.get(event.id))) changes.set(event.id, change);
        }
    }
    messageView.applyEvent(event);
}

// Room events can arrive before the corresponding rows exist. Keep only changes
// received during this read, including when earlier history and recovery overlap.
async function readMessagePage(url) {
    const changes = new Map();
    pendingMessagePages.add(changes);
    try {
        for (let attempt = 0; attempt < 2; attempt++) {
            changes.clear();
            const response = await fetchRead(url);
            if (!response.ok) return null;
            const data = await response.json();
            // On overflow, fetch a fresh snapshot once instead of dropping a deletion.
            if (changes.size > MAX_PAGE_CHANGES) continue;
            if (!changes.size) return data;
            for (const item of data.message ?? []) {
                const change = changes.get(item.id);
                if (shouldApplyMessageChange(change, item)) Object.assign(item, change);
            }
            return data;
        }
        return null;
    } finally {
        pendingMessagePages.delete(changes);
    }
}

async function loadHistory({previous = false, reset = false} = {}) {
    if (loadingHistory || (previous && !nextCursor)) {
        if (reset) throw new Error('이전 내역을 불러오는 중입니다.');
        return;
    }
    loadingHistory = true;
    try {
        const path = previous ? 'previous/load' : 'load';
        const cursor = previous ? nextCursor - 1 : 0;
        const older = previous && before ? '&before=' + encodeURIComponent(before) : '';
        const data = await readMessagePage(`/api/chat/${path}?roomId=${encodeURIComponent(roomId)}&cursor=${cursor}&limit=${CHAT_LIMIT}${older}`);
        if (pageLeaving) return;
        if (!(data?.result > 0)) {
            if (reset) throw new Error('최신 대화 내역을 확인할 수 없습니다.');
            alert('다시 시도하여주십시오');
            return;
        }

        if (reset) {
            document.querySelector('.list-group-flush').replaceChildren();
            renderedMessageIds.clear();
            latestMessage = null;
        }
        if (!previous) {
            lastKnownReadAt = data.lastReadAt || '';
            lastReadId = data.lastReadId || '';
        }
        before = data.before || null;
        const oldHeight = container.scrollHeight;
        prependMessages(data);
        if (!previous) window.fnNotificationArrived?.();
        nextCursor = data.nextCursor;
        if (previous) container.scrollTop = container.scrollHeight - oldHeight;
        else scrollToBottom();
    } catch (error) {
        if (reset) throw error;
        console.error('로드 오류', error);
    } finally {
        loadingHistory = false;
    }
}

async function recoverMessages(after) {
    if (recoveringMessages) return;
    if (!after) {
        await loadHistory();
        return;
    }
    recoveringMessages = true;
    try {
        const messages = document.querySelector('.list-group-flush');
        const stickToBottom = isScrolledToBottom();
        do {
            const url = `/api/chat/missed?roomId=${encodeURIComponent(roomId)}&after=${encodeURIComponent(after)}`;
            const data = await readMessagePage(url);
            if (!data) throw new Error('누락된 메시지를 불러오지 못했습니다.');
            for (const item of data.message) {
                if (trackRenderedMessage(item)) insertChatMessage(messages, item, data.img[item.id]);
            }
            messageView.refresh();
            after = data.hasMore ? data.message.at(-1)?.id : null;
        } while (after && !pageLeaving);
        if (stickToBottom) {
            scrollToBottom();
            markCurrentRoomRead();
        }
    } catch (error) {
        console.error('채팅 복구 오류:', error);
        if (!sender.hasPending()) sender.showStatus('최근 메시지를 확인하지 못했어요. 새로고침해 주세요.');
    } finally {
        recoveringMessages = false;
    }
}

async function updateMembership(method) {
    try {
        const response = await StudyClient.request(`/api/chat/rooms/${encodeURIComponent(roomId)}/membership`,
            {method, credentials: 'include'});
        if (response.ok) return true;
        const result = await response.json().catch(() => ({}));
        sender.showStatus(result.message || '채팅방 참여 상태를 변경할 수 없어요.');
    } catch (error) {
        sender.showStatus('채팅방 참여 상태를 변경하지 못했어요. 다시 시도해 주세요.');
    }
    return false;
}

function send(e) {
    if (e.key === 'Enter' && !e.shiftKey && !e.isComposing) {
        e.preventDefault();

        sendMsg();
    }
}

async function quit() {
    if (!confirm('이 채팅방에서 나갈까요? 마지막 참여자가 나가면 채팅방과 모든 메시지, 첨부 사진이 삭제됩니다.')) return;
    if (await updateMembership('DELETE')) window.location.replace('/chat/chatList');
}

function sendChatFrame(destination, payload) {
    const now = Date.now();
    sentFrames = sentFrames.filter(time => now - time < 60050);
    const burstReady = sentFrames.length >= 5 ? sentFrames.at(-5) + 1010 : 0;
    const minuteReady = sentFrames.length >= 120 ? sentFrames.at(-120) + 60050 : 0;
    const wait = Math.max(burstReady, minuteReady, socketBlockedUntil) - now;
    if (wait > 0) return wait;
    client.send(destination, {}, JSON.stringify(payload));
    sentFrames.push(now);
    return 0;
}

function sendMsg() {
    return sender.sendText();
}

function fnLoad(input) {
    return sender.sendImages(input);
}

function fnDraw(data) {
    if (!trackRenderedMessage(data)) return;

    const msgArea = document.querySelector('.list-group-flush');
    const mine = messageView.isMine(data);
    const shouldStickToBottom = isScrolledToBottom();

    insertChatMessage(msgArea, data, data.list);
    messageView.refresh();
    if (data.status === 'DELETED_FOR_ALL') return;
    if (!mine && document.body.dataset.callView === 'full') callChatToggle.textContent = '새 메시지 보기';

    if (mine || shouldStickToBottom) {
        scrollToBottom();
        if (!mine) hideNewMessageNotice();
        markCurrentRoomRead();
    } else {
        showNewMessageNotice(data);
    }
}

function insertChatMessage(list, data, images) {
    const row = messageView.createRow(data, images);
    const rows = list.querySelectorAll('.chat-message-row');
    if (!rows.length || !comesAfter(rows[rows.length - 1], row)) {
        list.append(row);
        return;
    }
    list.insertBefore(row, Array.from(rows).find(item => comesAfter(item, row)));
}

async function jumpToChatReference(id) {
    try {
        const response = await messageReference(id);
        if (response.status === 404 || response.status === 403) {
            window.ChatQuotes?.invalidate(id);
            return;
        }
        if (!response.ok) throw new Error('메시지를 불러오지 못했습니다.');
        const {message, img} = await response.json();
        if (hiddenMessages.has(id)) return;
        if (!document.getElementById('chat-message-' + id)) {
            const list = document.querySelector('.list-group-flush');
            renderedMessageIds.add(id);
            insertChatMessage(list, message, img[id]);
            messageView.refresh();
        }
        const row = document.getElementById('chat-message-' + id);
        row.tabIndex = -1;
        row.focus({preventScroll: true});
        row.scrollIntoView({block: 'center'});
    } catch (error) {
        alert(error.message);
    }
}

function comesAfter(item, earlier) {
    return item.dataset.messageOrder > earlier.dataset.messageOrder
        || (item.dataset.messageOrder === earlier.dataset.messageOrder && item.dataset.messageId > earlier.dataset.messageId);
}

function prependMessages(json) {
    const msgArea = document.querySelector('.list-group-flush');
    json.message.forEach(data => {
        if (!trackRenderedMessage(data)) return;
        msgArea.prepend(messageView.createRow(data, json.img[data.id]));
    });

    messageView.refresh();
}

const renderedMessageIds = new Set();

function trackRenderedMessage(data) {
    if (!data || !data.id) return true;
    sender.acknowledge(data);
    if (hiddenMessages.has(data.id)) return false;
    if (renderedMessageIds.has(data.id)) return false;

    renderedMessageIds.add(data.id);
    const time = data.registerTime;
    if (!latestMessage || time > latestMessage.time || (time === latestMessage.time && data.id > latestMessage.id)) {
        latestMessage = {id: data.id, time};
    }
    return true;
}

function scrollToBottom() {
    container.scrollTop = container.scrollHeight;
}

function isScrolledToBottom() {
    return container.scrollTop + container.clientHeight >= container.scrollHeight - 8;
}

// Keep the existing transcript, draft, socket and media elements mounted across both layouts.
// A remote video can arrive after chat opens and shrink the visible message area.
const callChatResize = typeof ResizeObserver === 'undefined' ? null : new ResizeObserver(() => {
    if (followCallChat) scrollToBottom();
});

window.callChat = {
    show() {
        if (!document.body.dataset.callView) setCallChatView('full');
    },
    toggle() {
        setCallChatView(document.body.dataset.callView === 'chat' ? 'full' : 'chat');
    },
    close() {
        setCallChatView('');
    }
};

function setCallChatView(view) {
    const body = document.body;
    if ((body.dataset.callView || '') === view) return;
    const atBottom = isScrolledToBottom();
    const open = view === 'chat';
    if (view) body.dataset.callView = view;
    else delete body.dataset.callView;
    document.getElementById('audio-call-panel').setAttribute('role', open ? 'region' : 'dialog');
    callChatToggle.setAttribute('aria-expanded', String(open));
    callChatToggle.textContent = open ? '통화 크게' : '채팅 보기';
    if (open) {
        followCallChat = atBottom;
        callChatResize?.observe(container);
        window.visualViewport?.addEventListener('resize', fitCallChat);
        fitCallChat();
    } else {
        callChatResize?.disconnect();
        window.visualViewport?.removeEventListener('resize', fitCallChat);
        body.style.removeProperty('--call-chat-height');
    }
    if (atBottom) scrollToBottom();
    markCurrentRoomRead();
}

function fitCallChat() {
    const viewport = window.visualViewport;
    if (!viewport || viewport.scale !== 1) return;
    document.body.style.setProperty('--call-chat-height', viewport.height + 'px');
}

function showNewMessageNotice(data) {
    const senderName = data.member.name || '알 수 없음';
    const message = messageView.displayText(data) || '새 메시지가 도착했습니다';

    newMessageNotice.innerText = `${senderName}: ${message}`;
    newMessageNotice.classList.remove('is-hidden');
}

function hideNewMessageNotice() {
    newMessageNotice.classList.add('is-hidden');
}

document.addEventListener('visibilitychange', markCurrentRoomRead);

function markCurrentRoomRead() {
    clearTimeout(readTimer);
    if (pageLeaving) return;
    if (!latestMessage?.id || !viewingLatestMessage()) {
        if (watchingLatest) activateChatPresence();
        return;
    }
    const wait = lastReadMarkAt + 2000 - Date.now();
    if (wait > 0) {
        readTimer = setTimeout(markCurrentRoomRead, wait);
        return;
    }
    lastReadMarkAt = Date.now();
    activateChatPresence(latestMessage.id);
}
