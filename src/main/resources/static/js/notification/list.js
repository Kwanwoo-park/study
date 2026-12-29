const notificationList = document.querySelector('.noti-ul');
const inboxMoreButton = document.getElementById('notification-more');
const notificationEmpty = document.getElementById('notification-empty');
const notificationRange = document.getElementById('notification-range');
const notificationError = document.getElementById('notification-error');
const notificationPeriods = [
    {value: 'DAY', label: '최근 24시간'},
    {value: 'WEEK', label: '최근 일주일'},
    {value: 'MONTH', label: '최근 한 달'},
    {value: 'ALL', label: '전체'},
];
const inboxGroupButtons = {
    ADMIN: {id: 'admin', label: '시스템'},
    FOLLOW: {id: 'follow', label: '팔로우'},
    FAVORITE: {id: 'favorite', label: '반응'},
    TRAN: {id: 'tran', label: '거래'},
    MEETING: {id: 'meeting', label: '모임'},
    TASK: {id: 'task', label: '그룹 할 일'},
    CHAT: {id: 'chat', label: '채팅'},
    COMMENT: {id: 'comment', label: '댓글'},
    REPLY: {id: 'reply', label: '답글'},
    CALL: {id: 'call', label: '통화'},
};
const unreadByGroup = {};
const inboxItemsById = new Map();
const deletedInboxIds = new Set();
let notificationGroup = '';
let inboxPeriodIndex = 0;
let inboxCursor = {hasMore: true};
let notificationLoading = false;

document.addEventListener('DOMContentLoaded', () => {
    loadNotification();
    // A navigation can be acknowledged while this page is suspended in the back/forward cache.
    window.addEventListener('pageshow', event => {
        if (event.persisted) fnClick(notificationGroup);
    });
});

async function loadNotification() {
    if (notificationLoading) return;
    notificationError.textContent = '';
    fnSetHistoryLoading(true);

    const period = notificationPeriods[inboxPeriodIndex];
    const params = new URLSearchParams({period: period.value});
    if (notificationGroup) params.set('group', notificationGroup);
    if (inboxCursor.asOf) params.set('asOf', inboxCursor.asOf);
    if (inboxCursor.nextBeforeTime) {
        params.set('beforeTime', inboxCursor.nextBeforeTime);
        params.set('beforeId', inboxCursor.nextBeforeId);
    }

    try {
        const response = await fetchRead(`/api/notification/history?${params}`);
        if (response.status === 429) {
            const seconds = Number(response.headers.get('Retry-After'));
            const wait = Number.isSafeInteger(seconds) && seconds > 0 ? seconds + '초 후' : '잠시 후';
            notificationError.textContent = `알림 조회 요청이 많습니다. ${wait} 다시 시도해 주세요.`;
            return;
        }
        const data = await response.json();
        if (!response.ok || data.result < 0) throw new Error('알림 조회 실패');

        const {asOf, nextBeforeTime, nextBeforeId, hasMore} = data;
        inboxCursor = {asOf, nextBeforeTime, nextBeforeId, hasMore};
        Object.keys(inboxGroupButtons).forEach(group => unreadByGroup[group] = 0);
        data.unreadCounts.forEach(item => unreadByGroup[item.group] = item.count);
        fnRenderUnreadCounts();
        data.list.forEach(original => {
            const key = String(original.id);
            if (deletedInboxIds.has(key)) return;
            const item = fnApplyReadWatermarks(original);
            const previous = inboxItemsById.get(key);
            if (previous && fnNotificationRevision(previous) > fnNotificationRevision(item)) return;
            inboxItemsById.set(key, item);
            fnDrawNotification(item);
        });
        notificationRange.textContent = `${period.label} 알림`;
    } catch {
        notificationError.textContent = '알림을 불러오지 못했습니다. 다시 시도해주세요.';
    } finally {
        fnSetHistoryLoading(false);
        fnUpdateInboxControls();
    }
}

function fnSetHistoryLoading(loading) {
    notificationLoading = loading;
    notificationList.setAttribute('aria-busy', String(loading));
    document.querySelectorAll('.noti-group button').forEach(button => button.disabled = loading);
    inboxMoreButton.disabled = loading;
    if (loading) inboxMoreButton.textContent = '불러오는 중…';
}

function fnUpdateInboxControls() {
    const failed = Boolean(notificationError.textContent);
    const nextPeriod = notificationPeriods[inboxPeriodIndex + 1];
    notificationEmpty.hidden = failed || notificationList.children.length > 0;
    inboxMoreButton.hidden = !failed && !inboxCursor.hasMore && !nextPeriod;
    if (failed) inboxMoreButton.textContent = '다시 시도';
    else if (inboxCursor.hasMore) inboxMoreButton.textContent = '더보기';
    else if (nextPeriod) inboxMoreButton.textContent = `더보기 · ${nextPeriod.label}`;
}

function fnLoadMoreNotifications() {
    if (notificationLoading) return;
    if (!inboxCursor.hasMore && notificationPeriods[inboxPeriodIndex + 1]) {
        inboxPeriodIndex++;
        inboxCursor.hasMore = true;
    }
    return loadNotification();
}

function fnClick(group) {
    if (notificationLoading) return;
    notificationGroup = group;
    inboxPeriodIndex = 0;
    inboxCursor = {hasMore: true};
    notificationList.replaceChildren();
    document.querySelectorAll('.noti-group button').forEach(button => {
        button.setAttribute('aria-pressed', String(button.dataset.group === group));
    });
    return loadNotification();
}

function fnDrawNotification(item, prepend = false) {
    const card = document.createElement('li');
    card.id = `notification-${item.id}`;
    card.className = 'notification-card';
    card.classList.toggle('is-read', item.readStatus === 'READ');

    const content = document.createElement('button');
    content.type = 'button';
    content.className = 'notification-content';
    content.onclick = () => {
        const target = [item.notiGroup, item.url, item.targetId, item.commentId, item.replyId];
        if (item.readStatus === 'READ') fnNotificationMove(...target);
        else fnOpenAfterRead(item.id, ...target);
    };
    const message = document.createElement('span');
    message.className = 'notification-message';
    message.textContent = item.message;
    const time = document.createElement('time');
    time.className = 'notification-time';
    time.dateTime = item.updateTime;
    time.textContent = new Date(item.updateTime).toLocaleString('ko-KR');
    content.append(message, time);

    const actions = document.createElement('div');
    actions.className = 'notification-actions';
    const readButton = document.createElement('button');
    readButton.type = 'button';
    readButton.className = 'btn btn-outline-dark mark-as-read-button';
    readButton.disabled = item.readStatus === 'READ';
    readButton.textContent = readButton.disabled ? '읽음' : '읽음으로 표시';
    readButton.onclick = () => fnRead(item.id);

    const deleteButton = document.createElement('button');
    deleteButton.type = 'button';
    deleteButton.className = 'btn btn-outline-danger notification-delete';
    deleteButton.textContent = '삭제';
    deleteButton.setAttribute('aria-label', `${item.message} 알림 삭제`);
    deleteButton.onclick = () => fnDeleteNotification(item.id, deleteButton);
    if (item.notiGroup === 'CHAT' && item.readStatus === 'UNREAD' && item.id > 0 && item.targetId &&
            typeof item.url === 'string' && /^[a-zA-Z0-9_-]{1,128}$/.test(item.url)) {
        readButton.textContent = '여기까지 읽음';
        readButton.onclick = () => fnReadChatAlert(item, readButton);
        const reply = document.createElement('button');
        reply.type = 'button';
        reply.className = 'btn btn-outline-primary inbox-reply-button';
        reply.textContent = '답장';
        reply.onclick = () => fnReplyToAlert(item);
        actions.append(reply);
    }
    actions.append(readButton, deleteButton);
    card.append(content, actions);

    const previousCard = document.getElementById(card.id);
    if (previousCard) previousCard.replaceWith(card);
    else if (prepend) notificationList.prepend(card);
    else notificationList.append(card);
}

function fnCurrentChatAlert(item) {
    const revision = fnNotificationRevision(item);
    return () => {
        const latest = inboxItemsById.get(String(item.id));
        return latest?.readStatus === 'UNREAD' && latest.url === item.url && latest.targetId === item.targetId &&
            fnNotificationRevision(latest) === revision && !deletedInboxIds.has(String(item.id));
    };
}

function fnSendChatAlert(item, action, extra = {}) {
    return fetch('/api/chat/rooms/' + encodeURIComponent(item.url) + '/alert', {
        method: 'POST', credentials: 'include', headers: {'Content-Type': 'application/json'},
        body: JSON.stringify({...extra, action, through: item.targetId, notification: item.id}),
    });
}

async function fnReadChatAlert(item, button) {
    const current = fnCurrentChatAlert(item);
    if (button.disabled || !current()) return;
    button.disabled = true;
    try {
        const response = await fnSendChatAlert(item, 'KW_READ');
        if (response.status === 409) {
            alert('새 메시지가 도착했습니다. 채팅방에서 최신 대화를 확인해 주세요.');
            return;
        }
        if (!response.ok || response.redirected) throw new Error();
        if (current()) fnMarkInboxItemRead(item.id);
        fnQueueUnreadDot();
    } catch {
        alert('채팅방의 읽음 상태를 반영하지 못했습니다. 참여 중인 방인지 확인해 주세요.');
    } finally {
        if (current()) button.disabled = false;
    }
}

function fnReplyToAlert(item) {
    const dialog = document.getElementById('inbox-reply');
    const form = dialog.querySelector('form');
    const text = form.querySelector('textarea');
    const error = form.querySelector('[role="alert"]');
    const cancel = form.querySelector('[type="button"]');
    const submit = form.querySelector('[type="submit"]');
    const current = fnCurrentChatAlert(item);
    form.reset();
    error.textContent = '';
    form.querySelector('.reply-source').textContent = item.message;
    let attempt;
    cancel.onclick = () => dialog.close();
    dialog.oncancel = event => { if (submit.disabled) event.preventDefault(); };
    form.onsubmit = async event => {
        event.preventDefault();
        const message = text.value.trim();
        if (submit.disabled || !message) return;
        if (!current()) {
            error.textContent = '알림이 변경됐습니다. 채팅방에서 최신 대화를 확인해 주세요.';
            return;
        }
        submit.disabled = cancel.disabled = text.disabled = true;
        error.textContent = '';
        try {
            if (attempt?.text !== message) attempt = {key: crypto.randomUUID(), text: message};
            const response = await fnSendChatAlert(item, 'KW_REPLY', attempt);
            if (response.status === 409) {
                error.textContent = '새 메시지가 도착했습니다. 채팅방에서 최신 대화를 확인해 주세요.';
                return;
            }
            if (!response.ok || response.redirected) throw new Error();
            if (current()) fnMarkInboxItemRead(item.id);
            fnQueueUnreadDot();
            dialog.close();
            form.reset();
        } catch {
            error.textContent = '답장을 보내지 못했습니다. 확인 후 다시 시도해 주세요.';
        } finally {
            submit.disabled = cancel.disabled = text.disabled = false;
        }
    };
    dialog.showModal();
}

async function fnRead(id) {
    if (await fnMarkRead(id)) {
        fnMarkInboxItemRead(id);
        return true;
    }
    alert('알림 읽음 처리에 실패했습니다. 다시 시도해주세요.');
    return false;
}

async function fnDeleteNotification(id, button) {
    if (!confirm('이 알림을 삭제할까요?')) return;
    button.disabled = true;
    try {
        const response = await fetch(`/api/notification/${id}`, {method: 'DELETE', credentials: 'include'});
        const data = await response.json();
        if (!response.ok || data.result < 0) throw new Error('알림 삭제 실패');
        fnMarkInboxItemRead(id);
        deletedInboxIds.add(String(id));
        inboxItemsById.delete(String(id));
        document.getElementById(`notification-${id}`).remove();
        fnQueueUnreadDot();
        fnUpdateInboxControls();
    } catch (error) {
        button.disabled = false;
        alert('알림을 삭제하지 못했습니다. 다시 시도해주세요.');
    }
}

function fnRenderUnreadCounts() {
    Object.entries(inboxGroupButtons).forEach(([group, info]) => {
        document.getElementById(info.id).textContent = `${info.label}(${unreadByGroup[group]})`;
    });
}

function fnMarkInboxItemRead(id) {
    const item = inboxItemsById.get(String(id));
    if (item && item.readStatus !== 'READ') {
        item.readStatus = 'READ';
        if (unreadByGroup[item.notiGroup] > 0) unreadByGroup[item.notiGroup]--;
        fnRenderUnreadCounts();
    }
    const card = document.getElementById(`notification-${id}`);
    if (!card) return;
    card.classList.add('is-read');
    card.querySelector('.inbox-reply-button')?.remove();
    const button = card.querySelector('.mark-as-read-button');
    button.textContent = '읽음';
    button.disabled = true;
}

function fnUpdateInbox(notification) {
    const key = String(notification.id);
    if (deletedInboxIds.has(key)) return;
    const previous = inboxItemsById.get(key);
    const revision = fnNotificationRevision(notification);
    if (previous && revision < fnNotificationRevision(previous)) return;
    if (notification.readStatus === 'READ') {
        fnMarkInboxItemRead(notification.id);
        inboxItemsById.set(key, notification);
        return;
    }
    // History already counts the whole inbox, including cached events outside this page.
    if (inboxCursor.asOf && revision && revision <= fnRevisionKey(inboxCursor.asOf)) return;
    inboxItemsById.set(key, notification);
    if ((!previous || previous.readStatus === 'READ') && unreadByGroup[notification.notiGroup] != null) {
        unreadByGroup[notification.notiGroup]++;
        fnRenderUnreadCounts();
    }
    if (inboxCursor.asOf && (!notificationGroup || notificationGroup === notification.notiGroup)) {
        fnDrawNotification(notification, true);
        fnUpdateInboxControls();
    }
}

function fnApplyInboxReadEvent(read) {
    inboxItemsById.forEach(item => {
        if (fnMatchesRead(item, read)) fnMarkInboxItemRead(item.id);
    });
    if (read.notificationId == null && read.notiGroup == null) {
        Object.keys(inboxGroupButtons).forEach(group => unreadByGroup[group] = 0);
        inboxItemsById.forEach(item => {
            if (item.readStatus === 'UNREAD') unreadByGroup[item.notiGroup]++;
        });
        fnRenderUnreadCounts();
    }
}

async function fnAllRead() {
    try {
        const response = await fetch('/api/notification/mark-all-as-read', {method: 'PATCH', credentials: 'include'});
        const data = await response.json();
        if (!response.ok || data.result < 0) throw new Error('읽음 처리 실패');
        fnHandleReadEvent({readBefore: data.readBefore});
    } catch (error) {
        alert('알림 상태를 변경하지 못했습니다. 다시 시도해주세요.');
    }
}
