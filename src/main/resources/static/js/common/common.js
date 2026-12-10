let activeIncomingAudioCall = null;
let incomingAudioCallTimeout = null;
let incomingAudioRingtoneContext = null;
let incomingAudioRingtoneInterval = null;
let audioCallNotificationPreference = null;
let audioCallNotificationPreferenceRequest = null;
let loadingVisibility = false;
const incomingAudioSystemNotifications = new Map();
const notificationReadWatermarks = new Map();
const notificationLatestEvents = new Map();

function fnRevisionKey(value) {
    if (!value) return '';
    const [whole, fraction = ''] = String(value).split('.');
    return `${whole}.${fraction.padEnd(9, '0')}`;
}

function fnMatchesRead(notification, read) {
    if (read.notificationId != null && String(read.notificationId) !== String(notification.id)) return false;
    if (read.notiGroup != null && (read.notiGroup !== notification.notiGroup || read.url !== notification.url)) return false;
    const revision = fnRevisionKey(notification.updateTime || notification.registerTime);
    return !revision || revision <= fnRevisionKey(read.readBefore);
}

function fnApplyReadWatermarks(notification) {
    const latest = notificationLatestEvents.get(String(notification.id));
    if (latest && latest.readStatus === 'READ'
            && fnRevisionKey(latest.updateTime || latest.registerTime)
                >= fnRevisionKey(notification.updateTime || notification.registerTime)) {
        return {...notification, readStatus: 'READ'};
    }
    for (const read of notificationReadWatermarks.values()) {
        if (fnMatchesRead(notification, read)) return {...notification, readStatus: 'READ'};
    }
    return notification;
}

function fnAcceptEvent(notification) {
    const key = String(notification.id);
    const previous = notificationLatestEvents.get(key);
    if (previous) {
        const order = fnRevisionKey(notification.updateTime || notification.registerTime)
            .localeCompare(fnRevisionKey(previous.updateTime || previous.registerTime));
        if (order < 0 || (order === 0 && previous.readStatus === 'READ' && notification.readStatus !== 'READ')) return false;
        if (order === 0 && previous.readStatus === notification.readStatus && previous.message === notification.message && previous.url === notification.url) return false;
    }
    notificationLatestEvents.set(key, notification);
    if (notificationLatestEvents.size > 1000) notificationLatestEvents.delete(notificationLatestEvents.keys().next().value);
    return true;
}

function fnHandleReadEvent(read) {
    if (!read || !read.readBefore) return;
    const key = read.notificationId != null ? `id:${read.notificationId}`
        : read.notiGroup != null ? `target:${read.notiGroup}:${read.url}` : 'all';
    const previous = notificationReadWatermarks.get(key);
    if (previous && fnRevisionKey(previous.readBefore) >= fnRevisionKey(read.readBefore)) return;
    notificationReadWatermarks.set(key, read);
    notificationLatestEvents.forEach((notification, id) => {
        if (fnMatchesRead(notification, read)) notificationLatestEvents.set(id, {...notification, readStatus: 'READ'});
    });

    const banner = document.getElementById('notification-banner');
    if (banner && banner.dataset.notification) {
        try {
            if (fnMatchesRead(JSON.parse(banner.dataset.notification), read)) banner.classList.add('d-none');
        } catch (error) {
            console.error('알림 표시 상태 처리 오류:', error);
        }
    }
    if (activeIncomingAudioCall && activeIncomingAudioCall.notificationId != null && fnMatchesRead({
        id: activeIncomingAudioCall.notificationId, notiGroup: 'CALL', url: activeIncomingAudioCall.url,
        registerTime: activeIncomingAudioCall.registerTime, updateTime: activeIncomingAudioCall.updateTime
    }, read)) fnCloseIncomingCall(activeIncomingAudioCall.callId);
    if (typeof fnApplyInboxReadEvent === 'function') fnApplyInboxReadEvent(read);
    fnUpdateUnreadDot();
}

document.addEventListener('DOMContentLoaded', function() {
    const nav = document.querySelector('.navi');
    if (nav) {
        nav.addEventListener('click', followNavLink);
        for (const link of nav.querySelectorAll('a[data-nav-replace]')) {
            if (link.pathname === location.pathname && (!link.search || link.search === location.search)) {
                link.setAttribute('aria-current', 'page');
            }
        }
    }
    fnInitSettingsMenu();
    fnLoadCallPreference().catch(() => {});
    fnUpdateUnreadDot();

    const eventSource = new EventSource('/api/notification/stream');

    eventSource.addEventListener('notification-read', function(event) {
        try {
            fnHandleReadEvent(JSON.parse(event.data));
        } catch (error) {
            console.error('알림 읽음 동기화 오류:', error);
        }
    });

    eventSource.addEventListener('notification', function(event) {
        try {
            fnReceiveNotification(JSON.parse(event.data));
        } catch (error) {
            console.error('SSE 메시지 처리 오류:', error);
        }
    });

    eventSource.onerror = function(event) {
        console.error('SSE 연결 오류:', event);

        if (event.readyState === EventSource.CONNECTING) {
            console.error('연결 재시도 중...');
        }
        else if (event.readyState === EventSource.CLOSED) {
            console.error('연결이 닫혔습니다');
        }
        console.error('상태:', event.readyState);
    };

    const notificationBanner = fnEnsureBanner();
    notificationBanner.querySelector('.btn-close').addEventListener('click', function(event) {
        event.stopPropagation();
        notificationBanner.classList.add('d-none');
        fnMarkRead(notificationBanner.dataset.notificationId);
    });

    window.addEventListener('beforeunload', function() {
        eventSource.close();
        fnStopRingtone();
        incomingAudioSystemNotifications.forEach(notification => notification.close());
        incomingAudioSystemNotifications.clear();
    });

    fnRestoreIncomingCall().catch(() => {});
});

function fnReceiveNotification(event) {
    const notification = fnApplyReadWatermarks(event);
    if (!fnAcceptEvent(notification) || !notification.message) return;

    fnUpdateUnreadDot();
    if (typeof fnUpdateInbox === 'function') fnUpdateInbox(notification);

    if (notification.readStatus === 'READ') {
        if (typeof fnMarkInboxItemRead === 'function') fnMarkInboxItemRead(notification.id);
        const banner = document.getElementById('notification-banner');
        if (banner && String(banner.dataset.notificationId) === String(notification.id)) {
            banner.classList.add('d-none');
        }
    }

    if (notification.notiGroup === 'CALL') {
        fnHandleCallAlert(notification).catch(error => console.error('통화 알림 처리 오류:', error));
        return;
    }
    if (!notification.readStatus || notification.readStatus === 'UNREAD') {
        fnShowBanner(notification);
    }
}

function fnShowBanner(notification) {
    const banner = fnEnsureBanner();
    banner.querySelector('#notification-message').textContent = notification.message;
    banner.classList.remove('d-none');
    banner.style.cursor = 'pointer';
    banner.dataset.notificationId = notification.id || '';
    banner.dataset.notification = JSON.stringify(notification);
    banner.onclick = function() {
        banner.classList.add('d-none');
        fnOpenAfterRead(notification.id, notification.notiGroup, notification.url);
    };

    setTimeout(() => banner.classList.add('d-none'), 5000);
}

async function fnHandleCallAlert(notification) {
    const details = fnParseAudioCallUrl(notification.url);
    if (!details) return;

    if (notification.readStatus === 'READ') {
        fnCloseIncomingCall(details.callId);
        return;
    }

    if (!await fnLoadCallPreference()) {
        fnCloseIncomingCall(details.callId);
        fnMarkRead(notification.id);
        return;
    }

    const activeSignal = await fnFetchIncomingCall(details.roomId);
    if (!activeSignal || activeSignal.callId !== details.callId) {
        fnCloseIncomingCall(details.callId);
        fnMarkRead(notification.id);
        return;
    }

    // A read/ended event can arrive while the preference and incoming-call requests are in flight.
    if (fnApplyReadWatermarks(notification).readStatus === 'READ') return;

    fnShowIncomingAudioCall({
        callId: details.callId,
        roomId: details.roomId,
        url: details.url,
        notificationId: notification.id,
        registerTime: notification.registerTime,
        updateTime: notification.updateTime,
        callerName: activeSignal.senderName || activeSignal.senderEmail || '상대방',
        video: activeSignal.video === true
    });
}

async function fnRestoreIncomingCall() {
    if (!await fnLoadCallPreference()) return;

    const signal = await fnFetchIncomingCall(null);
    if (!signal || !signal.callId || !signal.roomId) return;

    fnShowIncomingAudioCall({
        callId: signal.callId,
        roomId: signal.roomId,
        url: `/chat/chatRoom?roomId=${encodeURIComponent(signal.roomId)}&callId=${encodeURIComponent(signal.callId)}`,
        notificationId: null,
        callerName: signal.senderName || signal.senderEmail || '상대방',
        video: signal.video === true
    });
}

async function fnFetchIncomingCall(roomId) {
    const query = roomId ? `?roomId=${encodeURIComponent(roomId)}` : '';
    const response = await fetch(`/api/chat/audio/incoming${query}`, {
        credentials: 'include'
    });
    if (response.status === 204 || !response.ok) return null;
    return response.json();
}

function fnShowIncomingAudioCall(call) {
    if (activeIncomingAudioCall && activeIncomingAudioCall.callId !== call.callId) {
        fnCloseIncomingCall(activeIncomingAudioCall.callId);
    }

    activeIncomingAudioCall = call;
    const overlay = fnEnsureCallOverlay();
    overlay.querySelector('#incoming-audio-call-name').textContent = call.callerName;
    overlay.querySelector('#incoming-audio-call-kind').textContent = call.video ? '수신 영상 통화' : '수신 음성 통화';
    const acceptButton = overlay.querySelector('#incoming-audio-call-accept');
    acceptButton.setAttribute('aria-label', call.video ? '채팅방 열기' : '통화 받기');
    acceptButton.querySelector('.incoming-call-action-label').textContent = call.video ? '채팅방 열기' : '받기';
    overlay.classList.remove('is-hidden');
    document.body.classList.add('incoming-call-open');
    fnStartRingtone();
    fnShowCallAlert(call);

    window.clearTimeout(incomingAudioCallTimeout);
    incomingAudioCallTimeout = window.setTimeout(() => {
        if (!activeIncomingAudioCall || activeIncomingAudioCall.callId !== call.callId) return;
        fnRejectCall();
    }, 32000);
}

function fnCloseIncomingCall(callId) {
    if (activeIncomingAudioCall && callId && activeIncomingAudioCall.callId !== callId) return;
    const resolvedCallId = callId || activeIncomingAudioCall?.callId;
    window.clearTimeout(incomingAudioCallTimeout);
    incomingAudioCallTimeout = null;
    fnStopRingtone();

    const overlay = document.getElementById('incoming-audio-call-overlay');
    if (overlay) overlay.classList.add('is-hidden');
    document.body.classList.remove('incoming-call-open');
    if (resolvedCallId) {
        incomingAudioSystemNotifications.get(resolvedCallId)?.close();
        incomingAudioSystemNotifications.delete(resolvedCallId);
    }
    activeIncomingAudioCall = null;
}

function fnEnsureCallOverlay() {
    const existing = document.getElementById('incoming-audio-call-overlay');
    if (existing) return existing;

    const overlay = document.createElement('div');
    overlay.id = 'incoming-audio-call-overlay';
    overlay.className = 'incoming-audio-call-overlay is-hidden';
    overlay.setAttribute('role', 'dialog');
    overlay.setAttribute('aria-modal', 'true');
    overlay.setAttribute('aria-labelledby', 'incoming-audio-call-name');
    overlay.innerHTML = `
        <section class="incoming-audio-call-card">
            <span id="incoming-audio-call-kind" class="incoming-audio-call-eyebrow">수신 음성 통화</span>
            <div class="incoming-audio-call-pulse" aria-hidden="true">
                <svg viewBox="0 0 24 24" role="img">
                    <path d="M6.6 10.8c1.7 3.3 3.3 4.9 6.6 6.6l2.2-2.2c.3-.3.7-.4 1.1-.2 1.2.4 2.5.7 3.8.7.6 0 1 .4 1 1V20c0 .6-.4 1-1 1C10.7 21 3 13.3 3 3.7c0-.6.4-1 1-1h3.4c.6 0 1 .4 1 1 0 1.3.2 2.6.7 3.8.1.4 0 .8-.2 1.1l-2.3 2.2z"/>
                </svg>
            </div>
            <h2 id="incoming-audio-call-name">상대방</h2>
            <div class="incoming-audio-call-actions">
                <button type="button" id="incoming-audio-call-reject" class="incoming-call-action reject" aria-label="통화 거절">
                    <span class="incoming-call-action-icon">✕</span><span>거절</span>
                </button>
                <button type="button" id="incoming-audio-call-accept" class="incoming-call-action accept" aria-label="통화 받기">
                    <span class="incoming-call-action-icon">✓</span><span class="incoming-call-action-label">받기</span>
                </button>
            </div>
        </section>`;
    overlay.querySelector('#incoming-audio-call-reject').addEventListener('click', fnRejectCall);
    overlay.querySelector('#incoming-audio-call-accept').addEventListener('click', fnAcceptCall);
    document.body.appendChild(overlay);
    return overlay;
}

async function fnRejectCall() {
    const call = activeIncomingAudioCall;
    if (!call) return;
    fnCloseIncomingCall(call.callId);
    fnMarkRead(call.notificationId);
    try {
        await fetch(`/api/chat/audio/${encodeURIComponent(call.callId)}/reject`, {
            method: 'POST',
            credentials: 'include'
        });
    } catch (error) {
        console.error('통화 거절 오류:', error);
    }
}

function fnAcceptCall() {
    const call = activeIncomingAudioCall;
    if (!call) return;
    fnCloseIncomingCall(call.callId);
    fnMarkRead(call.notificationId);
    const target = new URL(call.url, window.location.origin);
    if (call.video) target.searchParams.delete('acceptAudioCall');
    else target.searchParams.set('acceptAudioCall', call.callId);
    window.location.href = target.pathname + target.search;
}

function fnParseAudioCallUrl(value) {
    if (!value) return null;
    try {
        const target = new URL(value, window.location.origin);
        if (target.origin !== window.location.origin || target.pathname !== '/chat/chatRoom') return null;
        const roomId = target.searchParams.get('roomId');
        const callId = target.searchParams.get('callId');
        if (!roomId || !callId) return null;
        return {roomId, callId, url: target.pathname + target.search};
    } catch (error) {
        return null;
    }
}

function fnShowCallAlert(call) {
    if (!('Notification' in window) || Notification.permission !== 'granted') return;
    const callKind = call.video ? '영상 통화' : '그룹 음성 통화';
    const notification = new Notification(`수신 ${callKind}`, {
        body: `${call.callerName}님이 ${callKind}를 요청했습니다.`,
        tag: `audio-call-${call.callId}`,
        renotify: true,
        requireInteraction: true
    });
    incomingAudioSystemNotifications.set(call.callId, notification);
    notification.onclick = function() {
        window.focus();
        notification.close();
        fnAcceptCall();
    };
}

function fnStartRingtone() {
    fnStopRingtone();
    if (navigator.vibrate) navigator.vibrate([400, 200, 400, 800]);
    const AudioContextClass = window.AudioContext || window.webkitAudioContext;
    if (!AudioContextClass) return;
    try {
        incomingAudioRingtoneContext = new AudioContextClass();
        const playTone = () => {
            if (!incomingAudioRingtoneContext) return;
            const oscillator = incomingAudioRingtoneContext.createOscillator();
            const gain = incomingAudioRingtoneContext.createGain();
            oscillator.frequency.value = 520;
            gain.gain.setValueAtTime(0.0001, incomingAudioRingtoneContext.currentTime);
            gain.gain.exponentialRampToValueAtTime(0.1, incomingAudioRingtoneContext.currentTime + 0.03);
            gain.gain.exponentialRampToValueAtTime(0.0001, incomingAudioRingtoneContext.currentTime + 0.65);
            oscillator.connect(gain).connect(incomingAudioRingtoneContext.destination);
            oscillator.start();
            oscillator.stop(incomingAudioRingtoneContext.currentTime + 0.7);
        };
        incomingAudioRingtoneContext.resume().then(playTone).catch(() => {});
        incomingAudioRingtoneInterval = window.setInterval(playTone, 1900);
    } catch (error) {
        incomingAudioRingtoneContext = null;
    }
}

function fnStopRingtone() {
    window.clearInterval(incomingAudioRingtoneInterval);
    incomingAudioRingtoneInterval = null;
    if (incomingAudioRingtoneContext) incomingAudioRingtoneContext.close().catch(() => {});
    incomingAudioRingtoneContext = null;
    if (navigator.vibrate) navigator.vibrate(0);
}

function fnEnsureBanner() {
    const existing = document.getElementById('notification-banner');
    if (existing) return existing;

    const banner = document.createElement('div');
    banner.id = 'notification-banner';
    banner.className = 'alert alert-info d-none position-fixed top-0 end-0 m-3';
    banner.setAttribute('role', 'alert');
    banner.innerHTML = '<span id="notification-message">새 알림</span>'
        + '<button type="button" class="btn-close" aria-label="Close">닫기</button>';
    document.body.appendChild(banner);
    return banner;
}

async function fnLoadCallPreference() {
    if (audioCallNotificationPreference !== null) {
        return audioCallNotificationPreference;
    }
    if (audioCallNotificationPreferenceRequest) {
        return audioCallNotificationPreferenceRequest;
    }

    audioCallNotificationPreferenceRequest = fetch('/api/chat/audio/preference', {
        credentials: 'include',
    }).then(async response => {
        const data = await response.json();
        if (!response.ok || data.result < 0 || typeof data.enabled !== 'boolean') throw new Error(data.message || '통화 알림 설정 조회 실패');
        audioCallNotificationPreference = data.enabled;
        const control = document.getElementById('call-alert-switch');
        if (control) {
            renderSettingSwitch(control, data.enabled);
            control.disabled = false;
        }
        return audioCallNotificationPreference;
    }).catch(error => {
        const control = document.getElementById('call-alert-switch');
        if (control) control.querySelector('[data-switch-state]').textContent = '조회 실패';
        console.error('통화 알림 설정 조회 오류:', error);
        return true;
    }).finally(() => {
        audioCallNotificationPreferenceRequest = null;
    });

    return audioCallNotificationPreferenceRequest;
}

async function fnSetCallPreference(event) {
    const control = event.currentTarget;
    if (control.disabled || audioCallNotificationPreference === null) return;
    const enabled = !audioCallNotificationPreference;
    control.disabled = true;

    try {
        const response = await fetch('/api/chat/audio/preference', {
            method: 'PATCH',
            headers: {
                'Content-Type': 'application/json; charset=utf-8',
            },
            credentials: 'include',
            body: JSON.stringify({enabled}),
        });
        const data = await response.json();
        if (!response.ok || data.result < 0 || typeof data.enabled !== 'boolean') {
            throw new Error(data.message || '통화 알림 설정 변경 실패');
        }

        audioCallNotificationPreference = data.enabled;
        renderSettingSwitch(control, data.enabled);

        if (!audioCallNotificationPreference) {
            fnCloseIncomingCall();
            incomingAudioSystemNotifications.forEach(notification => notification.close());
            incomingAudioSystemNotifications.clear();
            alert('통화 알림을 미허용으로 설정했습니다. 이제 통화 요청이 오지 않습니다.');
            return;
        }

        await fnRequestCallAlertPermission();
    } catch (error) {
        console.error('통화 알림 설정 변경 오류:', error);
        alert(error.message || '통화 알림 설정을 변경하지 못했습니다.');
    } finally {
        control.disabled = false;
    }
}

function renderSettingSwitch(control, enabled) {
    control.setAttribute('aria-checked', String(enabled));
    control.querySelector('[data-switch-state]').textContent = enabled ? control.dataset.on : control.dataset.off;
}

async function fnRequestCallAlertPermission() {
    if (!('Notification' in window)) {
        alert('통화 알림을 허용했습니다. 이 브라우저에서는 사이트를 열어둔 경우에만 알림을 받을 수 있습니다.');
        return;
    }

    const permission = Notification.permission === 'granted'
        ? 'granted'
        : await Notification.requestPermission();
    alert(permission === 'granted'
        ? '통화 알림을 허용했습니다.'
        : '통화 알림을 허용했습니다. 화면 밖 시스템 알림은 브라우저 설정에서도 허용해주세요.');
}

function fnInitSettingsMenu() {
    const settings = document.querySelector('.nav-settings');
    const toggle = document.getElementById('navSettingsToggle');
    const menu = document.getElementById('navSettingsMenu');

    if (!settings || !toggle || !menu) return;

    document.getElementById('call-alert-switch')?.addEventListener('click', fnSetCallPreference);
    document.getElementById('profile-public-switch')?.addEventListener('click', fnSetMemberVisibility);
    toggle.addEventListener('click', function(event) {
        event.stopPropagation();
        const isOpen = settings.classList.toggle('open');
        toggle.setAttribute('aria-expanded', String(isOpen));
        toggle.setAttribute('aria-label', isOpen ? '개인 설정 닫기' : '개인 설정 열기');
        menu.setAttribute('aria-hidden', String(!isOpen));
        if (isOpen) {
            fnLoadMemberVisibility();
            fnLoadCallPreference();
        }
    });

    menu.addEventListener('click', function(event) {
        event.stopPropagation();
    });

    document.addEventListener('click', function() {
        fnCloseSettingsMenu();
    });

    document.addEventListener('keydown', function(event) {
        if (event.key === 'Escape') {
            fnCloseSettingsMenu();
            toggle.focus();
        }
    });
}

function fnCloseSettingsMenu() {
    const settings = document.querySelector('.nav-settings');
    const toggle = document.getElementById('navSettingsToggle');
    const menu = document.getElementById('navSettingsMenu');

    if (!settings || !toggle || !menu) return;

    settings.classList.remove('open');
    toggle.setAttribute('aria-expanded', 'false');
    toggle.setAttribute('aria-label', '개인 설정 열기');
    menu.setAttribute('aria-hidden', 'true');
}

function fnSetUnreadDot(unreadCount) {
    const notificationNavIcon = document.getElementById('notification-nav-icon');
    if (!notificationNavIcon) return;

    const count = Number(unreadCount);
    const hasUnread = count > 0;
    const notificationCountBadge = document.getElementById('notification-unread-count');

    notificationNavIcon.classList.toggle('active', hasUnread);
    notificationNavIcon.setAttribute('aria-label', hasUnread ? `미확인 알림 ${count}개` : '미확인 알림 없음');

    if (!notificationCountBadge) return;

    notificationCountBadge.textContent = hasUnread ? (count > 99 ? '99+' : String(count)) : '';
    notificationCountBadge.setAttribute('aria-hidden', hasUnread ? 'false' : 'true');
}

function fnUpdateUnreadDot() {
    fetch('/api/notification/count/unread', {
        credentials: "include",
    })
    .then((response) => response.json())
    .then((json) => {
        if (json['result'] <= 0) return;
        fnSetUnreadDot(json['count']);
    })
    .catch((error) => {
        console.error('읽지 않은 알림 수 조회 오류:', error);
    });
}

function fnMarkRead(id) {
    if (!id) return Promise.resolve(false);

    return fetch(`/api/notification/mark-as-read?id=` + encodeURIComponent(id), {
        method: 'PATCH',
        headers: {
            "Content-Type": "application/json; charset=utf-8",
        },
        credentials: "include",
    })
    .then((response) => response.json())
    .then((json) => {
        const isUpdated = json['result'] > 0;
        if (isUpdated) fnUpdateUnreadDot();
        return isUpdated;
    })
    .catch((error) => {
        console.error('알림 읽음 처리 오류:', error);
        return false;
    });
}

function fnOpenAfterRead(id, group, url) {
    fnMarkRead(id).then(updated => {
        if (!updated) {
            alert('알림 읽음 처리에 실패했습니다. 다시 시도해주세요.');
            return;
        }
        fnNotificationMove(group, url);
    });
}

function followNavLink(event) {
    const link = event.target.closest('.navi a[data-nav-replace]');
    if (!link || event.defaultPrevented || event.button !== 0 ||
        event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return;
    event.preventDefault();
    location.replace(link.href);
}

async function fnLoadMemberVisibility() {
    const control = document.getElementById('profile-public-switch');
    if (!control || loadingVisibility || control.dataset.saving) return;
    loadingVisibility = true;
    control.disabled = true;
    try {
        const response = await fetch('/api/mobile/auth/me', {credentials: 'include', cache: 'no-store'});
        const {visibility} = await response.json();
        if (!response.ok || !['PRIVATE', 'PUBLIC'].includes(visibility)) throw new Error('프로필 공개 설정 조회 실패');
        renderSettingSwitch(control, visibility === 'PUBLIC');
        control.disabled = false;
    } catch (error) {
        control.querySelector('[data-switch-state]').textContent = '조회 실패';
        console.error('프로필 공개 설정 조회 오류:', error);
    } finally {
        loadingVisibility = false;
    }
}

async function fnSetMemberVisibility(event) {
    const control = event.currentTarget;
    if (control.disabled) return;
    const visibility = control.getAttribute('aria-checked') === 'true' ? 'PRIVATE' : 'PUBLIC';
    control.disabled = true;
    control.dataset.saving = 'true';
    try {
        const response = await fetch('/api/member/visibility', {
            method: 'PATCH',
            headers: {'Content-Type': 'application/json; charset=utf-8'},
            credentials: 'include',
            body: JSON.stringify({visibility}),
        });
        const data = await response.json();
        if (!response.ok || data.result < 0 || !['PRIVATE', 'PUBLIC'].includes(data.visibility)) {
            throw new Error(data.message || '공개 설정 저장에 실패했습니다.');
        }
        renderSettingSwitch(control, data.visibility === 'PUBLIC');
    } catch (error) {
        alert(error.message || '공개 설정 저장에 실패했습니다.');
    } finally {
        delete control.dataset.saving;
        control.disabled = false;
    }
}

function fnNavigationLogout() {
    fetch('/api/member/logout', {
        credentials: 'include',
    })
    .then((response) => response.json())
    .then((json) => {
        if (json.result > 0) {
            location.replace('/member/login');
            return;
        }

        alert('다시 시도하여주십시오');
    })
    .catch(() => {
        alert('로그아웃에 실패했습니다.');
    });
}

function fnDetail(email) {
    location.replace(`/member/detail?email=` + email);
}

function fnNotificationMove(group, url) {
    if (group == "CHAT")
        window.location.href = `/chat/chatRoom?roomId=` + url;
    else if (group == "CALL") {
        const call = fnParseAudioCallUrl(url);
        if (call) window.location.href = call.url;
    }
    else if (group == "COMMENT" || group == "REPLY")
        window.location.href = `/comment?id=` + url;
    else if (group == "FAVORITE")
        window.location.href = `/board/view?id=` + url;
    else if (group == "TRAN")
        window.location.href = `/account/transactions?account=` + encodeURIComponent(url);
    else if (group == "ADMIN" && typeof url === 'string'
            && (url === '/todo' || url.startsWith('/admin/report') || url.startsWith('/admin/appeal')))
        window.location.href = url;
}
