const roomId = document.querySelector("#room").value;
const email = document.querySelector("#email").value;
const isAdmin = document.querySelector("#isAdmin").value === 'true';
const flag = document.querySelector("#flag").value;

const newMessageNotice = document.getElementById('new-message-notice');
const CHAT_LIMIT = 10;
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

    if (isScrolledToBottom()) hideNewMessageNotice();
    markCurrentRoomRead();
})

const roomMembership = prepareRoom();

function prepareRoom() {
    if (flag !== 'true') {
        connectChatSocket();
        return Promise.resolve(true);
    }
    return updateMembership('PUT').then(joined => {
        if (joined) connectChatSocket();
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
    const reconnecting = hasConnected;
    const lastSeenId = latestMessage?.id;
    hasConnected = true;
    reconnectAttempt = 0;
    reconnectTimer = null;
    client.subscribe("/sub/chat/room/" + roomId, onMessageReceived);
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

function refreshPresence() {
    if (pageLeaving) return;
    activateChatPresence(!document.hidden && isScrolledToBottom() ? latestMessage?.id : null);
}

function activateChatPresence(through) {
    watchingLatest = Boolean(through);
    const query = new URLSearchParams({roomId});
    if (through) query.set('through', through);
    fetch('/api/chat/presence/active?' + query, {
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
    if (navigator.sendBeacon) {
        navigator.sendBeacon(url);
        return;
    }

    fetch(url, {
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
        messageView.applyEvent(json);
        return;
    }

    fnDraw(json)
    window.dispatchEvent(new CustomEvent('chat:room-details-change', {detail: {roomId, type: json.type}}));
}

async function loadHistory({previous = false} = {}) {
    if (loadingHistory || (previous && !nextCursor)) return;
    loadingHistory = true;
    try {
        const path = previous ? 'previous/load' : 'load';
        const cursor = previous ? nextCursor - 1 : 0;
        const older = previous && before ? '&before=' + encodeURIComponent(before) : '';
        const response = await fetchRead(`/api/chat/${path}?roomId=${encodeURIComponent(roomId)}&cursor=${cursor}&limit=${CHAT_LIMIT}${older}`);
        const data = await response.json();
        if (pageLeaving) return;
        if (!response.ok || !(data.result > 0)) {
            alert('다시 시도하여주십시오');
            return;
        }

        if (!previous) {
            lastKnownReadAt = data.lastReadAt || '';
            lastReadId = data.lastReadId || '';
        }
        before = data.before || null;
        const oldHeight = container.scrollHeight;
        prependMessages(data);
        nextCursor = data.nextCursor;
        if (previous) container.scrollTop = container.scrollHeight - oldHeight;
        else scrollToBottom();
    } catch (error) {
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
            const response = await fetchRead(url);
            if (!response.ok) throw new Error('누락된 메시지를 불러오지 못했습니다.');
            const data = await response.json();
            for (const item of data.message) {
                if (trackRenderedMessage(item)) insertChatMessage(messages, item, data.img[item.id]);
            }
            after = data.hasMore ? data.message.at(-1)?.id : null;
        } while (after && !pageLeaving);
        messageView.refresh();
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
        const response = await fetch(`/api/chat/rooms/${encodeURIComponent(roomId)}/membership`,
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
    if (await updateMembership('DELETE')) history.back();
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
        const response = await fetch(`/api/chat/message/${encodeURIComponent(id)}/reference?roomId=${encodeURIComponent(roomId)}`,
            {credentials: 'include', cache: 'no-store'});
        if (response.status === 404 || response.status === 403) {
            window.ChatQuotes?.invalidate(id);
            return;
        }
        if (!response.ok) throw new Error('메시지를 불러오지 못했습니다.');
        const {message, img} = await response.json();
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

function showNewMessageNotice(data) {
    const senderName = data.member.name || '알 수 없음';
    const message = data.message || '새 메시지가 도착했습니다';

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
    if (document.hidden || !latestMessage?.id || !isScrolledToBottom()) {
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
