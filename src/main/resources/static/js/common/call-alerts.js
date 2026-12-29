function createCallAlerts({markRead, matchesRead, applyReadWatermarks, renderSwitch}) {
    let incomingCall = null;
    let incomingCallTimer = null;
    const callRingtone = createRingtone({
        frequency: 520, volume: 0.1, duration: 0.7, interval: 1900, vibration: [400, 200, 400, 800],
    });
    let callAlertsEnabled = null;
    let callPreferenceRequest = null;
    const systemCallAlerts = new Map();

    async function receive(notification) {
        const details = parseUrl(notification.url);
        if (!details) return;

        if (notification.readStatus === 'READ') {
            closeCall(details.callId);
            return;
        }

        if (!await loadPreference()) {
            closeCall(details.callId);
            markRead(notification.id);
            return;
        }

        const activeSignal = await fetchCall(details.roomId);
        if (!activeSignal || activeSignal.callId !== details.callId) {
            closeCall(details.callId);
            markRead(notification.id);
            return;
        }

        // A read/ended event can arrive while the preference and incoming-call requests are in flight.
        if (applyReadWatermarks(notification).readStatus === 'READ' || (await loadDeviceAlerts()).calls !== true) return;

        showCall({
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

    async function restore() {
        if (!await loadPreference() || (await loadDeviceAlerts()).calls !== true) return;

        const signal = await fetchCall(null);
        if (!signal || !signal.callId || !signal.roomId) return;
        if ((await loadDeviceAlerts()).calls !== true) return;

        showCall({
            callId: signal.callId,
            roomId: signal.roomId,
            url: `/chat/chatRoom?roomId=${encodeURIComponent(signal.roomId)}&callId=${encodeURIComponent(signal.callId)}`,
            notificationId: null,
            callerName: signal.senderName || signal.senderEmail || '상대방',
            video: signal.video === true
        });
    }

    async function fetchCall(roomId) {
        const query = roomId ? `?roomId=${encodeURIComponent(roomId)}` : '';
        const response = await fetchRead(`/api/chat/audio/incoming${query}`);
        if (response.status === 204 || !response.ok) return null;
        return response.json();
    }

    function showCall(call) {
        if (incomingCall && incomingCall.callId !== call.callId) {
            closeCall(incomingCall.callId);
        }

        incomingCall = call;
        const overlay = getOverlay();
        overlay.querySelector('#incoming-audio-call-name').textContent = call.callerName;
        overlay.querySelector('#incoming-audio-call-kind').textContent = call.video ? '수신 영상 통화' : '수신 음성 통화';
        const acceptButton = overlay.querySelector('#incoming-audio-call-accept');
        acceptButton.setAttribute('aria-label', call.video ? '채팅방 열기' : '통화 받기');
        acceptButton.querySelector('.incoming-call-action-label').textContent = call.video ? '채팅방 열기' : '받기';
        overlay.classList.remove('is-hidden');
        document.body.classList.add('incoming-call-open');
        callRingtone.start();
        notify(call);

        window.clearTimeout(incomingCallTimer);
        incomingCallTimer = window.setTimeout(() => {
            if (!incomingCall || incomingCall.callId !== call.callId) return;
            rejectCall();
        }, 32000);
    }

    function closeCall(callId) {
        if (incomingCall && callId && incomingCall.callId !== callId) return;
        const resolvedCallId = callId || incomingCall?.callId;
        window.clearTimeout(incomingCallTimer);
        incomingCallTimer = null;
        callRingtone.stop();

        const overlay = document.getElementById('incoming-audio-call-overlay');
        if (overlay) overlay.classList.add('is-hidden');
        document.body.classList.remove('incoming-call-open');
        if (resolvedCallId) {
            systemCallAlerts.get(resolvedCallId)?.close();
            systemCallAlerts.delete(resolvedCallId);
        }
        incomingCall = null;
    }

    function getOverlay() {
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
                <button type="button" id="incoming-audio-call-listen" class="btn btn-outline-light rounded-pill">듣기만</button>
                <div class="incoming-audio-call-actions">
                    <button type="button" id="incoming-audio-call-reject" class="incoming-call-action reject" aria-label="통화 거절">
                        <span class="incoming-call-action-icon">✕</span><span>거절</span>
                    </button>
                    <button type="button" id="incoming-audio-call-accept" class="incoming-call-action accept" aria-label="통화 받기">
                        <span class="incoming-call-action-icon">✓</span><span class="incoming-call-action-label">받기</span>
                    </button>
                </div>
            </section>`;
        overlay.querySelector('#incoming-audio-call-reject').addEventListener('click', rejectCall);
        overlay.querySelector('#incoming-audio-call-accept').addEventListener('click', () => acceptCall());
        overlay.querySelector('#incoming-audio-call-listen').addEventListener('click', () => acceptCall(true));
        document.body.appendChild(overlay);
        return overlay;
    }

    async function rejectCall() {
        const call = incomingCall;
        if (!call) return;
        closeCall(call.callId);
        markRead(call.notificationId);
        try {
            await fetch(`/api/chat/audio/${encodeURIComponent(call.callId)}/reject`, {
                method: 'POST',
                credentials: 'include'
            });
        } catch (error) {
            console.error('통화 거절 오류:', error);
        }
    }

    function acceptCall(listenOnly = false) {
        const call = incomingCall;
        if (!call) return;
        closeCall(call.callId);
        markRead(call.notificationId);
        const target = new URL(call.url, window.location.origin);
        if (listenOnly) target.searchParams.set('listenOnly', '1');
        else target.searchParams.delete('listenOnly');
        if (call.video && !listenOnly) target.searchParams.delete('acceptAudioCall');
        else target.searchParams.set('acceptAudioCall', call.callId);
        window.location.href = target.pathname + target.search;
    }

    function parseUrl(value) {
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

    function notify(call) {
        if (!('Notification' in window) || Notification.permission !== 'granted') return;
        const callKind = call.video ? '영상 통화' : '그룹 음성 통화';
        const notification = new Notification(`수신 ${callKind}`, {
            body: `${call.callerName}님이 ${callKind}를 요청했습니다.`,
            tag: `audio-call-${call.callId}`,
            renotify: true,
            requireInteraction: true
        });
        systemCallAlerts.set(call.callId, notification);
        notification.onclick = function() {
            window.focus();
            notification.close();
            acceptCall();
        };
    }

    async function loadPreference() {
        if (callAlertsEnabled !== null) {
            return callAlertsEnabled;
        }
        if (callPreferenceRequest) {
            return callPreferenceRequest;
        }

        callPreferenceRequest = fetchRead('/api/chat/audio/preference').then(async response => {
            const data = await response.json();
            if (!response.ok || data.result < 0 || typeof data.enabled !== 'boolean') throw new Error(data.message || '통화 알림 설정 조회 실패');
            callAlertsEnabled = data.enabled;
            const control = document.getElementById('call-alert-switch');
            if (control) {
                renderSwitch(control, data.enabled);
                control.disabled = false;
            }
            return callAlertsEnabled;
        }).catch(error => {
            const control = document.getElementById('call-alert-switch');
            if (control) control.querySelector('[data-switch-state]').textContent = '조회 실패';
            console.error('통화 알림 설정 조회 오류:', error);
            return true;
        }).finally(() => {
            callPreferenceRequest = null;
        });

        return callPreferenceRequest;
    }

    async function togglePreference(event) {
        const control = event.currentTarget;
        if (control.disabled || callAlertsEnabled === null) return;
        const enabled = !callAlertsEnabled;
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

            callAlertsEnabled = data.enabled;
            renderSwitch(control, data.enabled);

            if (!callAlertsEnabled) {
                dispose();
                alert('통화 알림을 미허용으로 설정했습니다. 이제 통화 요청이 오지 않습니다.');
                return;
            }

            await requestPermission();
        } catch (error) {
            console.error('통화 알림 설정 변경 오류:', error);
            alert(error.message || '통화 알림 설정을 변경하지 못했습니다.');
        } finally {
            control.disabled = false;
        }
    }

    async function requestPermission() {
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

    function handleRead(read) {
        if (incomingCall?.notificationId == null) return;
        const {notificationId, url, registerTime, updateTime} = incomingCall;
        if (matchesRead({id: notificationId, notiGroup: 'CALL', url, registerTime, updateTime}, read)) {
            closeCall(incomingCall.callId);
        }
    }

    function dispose() {
        closeCall();
        systemCallAlerts.forEach(notification => notification.close());
        systemCallAlerts.clear();
    }

    return {restore, receive, handleRead, loadPreference, togglePreference, parseUrl, dispose};
}
