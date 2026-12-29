(function () {
    const startButton = document.getElementById('audio-call-start');
    const videoStartButton = document.getElementById('video-call-start');
    const panel = document.getElementById('audio-call-panel');
    const chatButton = document.getElementById('audio-call-chat');
    const statusText = document.getElementById('audio-call-status');
    const acceptButton = document.getElementById('audio-call-accept');
    const listenButton = document.getElementById('audio-call-listen');
    const playButton = document.getElementById('audio-call-play');
    const rejectButton = document.getElementById('audio-call-reject');
    const muteButton = document.getElementById('audio-call-mute');
    const cameraButton = document.getElementById('video-call-camera');
    const shareButton = document.getElementById('video-call-share');
    const videoGrid = document.getElementById('video-call-grid');
    const callVisual = document.getElementById('audio-call-visual');
    const hangupButton = document.getElementById('audio-call-hangup');
    const remoteAudioContainer = document.getElementById('audio-call-remotes');
    const participantList = document.getElementById('audio-call-participants');
    const connectionText = document.getElementById('audio-call-connection');
    const muteStatus = document.getElementById('audio-call-mute-status');
    const durationText = document.getElementById('audio-call-duration');
    const deviceControls = document.getElementById('audio-call-devices');
    const inputSelect = document.getElementById('audio-call-input');
    const outputSelect = document.getElementById('audio-call-output');
    const joinedCallSignals = new Set(['ACCEPT', 'ACCEPTED', 'OFFER', 'ANSWER', 'ICE_CANDIDATE', 'REJOIN', 'REPLACED']);

    let rtcConfig = null;
    let stompClient = null;
    let subscription = null;
    let localStream = null;
    let activeCallId = null;
    let resumeKey = null;
    let resumeDeadline = 0;
    let resumeTimer = null;
    let heldSignals = [];
    let videoCall = false;
    let incomingCaller = '';
    let callTimeout = null;
    let callNoticeTimeout = null;
    let keepAliveInterval = null;
    let incomingCallTimeout = null;
    let durationInterval = null;
    let connectedAt = null;
    const ringtone = createRingtone({
        frequency: 440, volume: 0.12, duration: 0.6, interval: 1800, vibration: [250, 150, 250],
    });
    let wakeLock = null;
    let joinedCall = false;
    let pendingInvitation = null;
    const params = new URLSearchParams(window.location.search);
    let autoAcceptCallId = params.get('acceptAudioCall');
    const autoListen = params.get('listenOnly') === '1';
    const peerConnections = new Map();
    const media = callMedia(peerConnections);
    const screen = callScreenShare(peerConnections, options => navigator.mediaDevices.getDisplayMedia(options), (track, sharing) => {
        const preview = videoGrid.querySelector('.video-call-preview');
        if (preview) {
            preview.srcObject = new MediaStream([track]);
            preview.style.transform = sharing ? 'none' : '';
        }
        cameraButton.disabled = sharing || track.readyState === 'ended';
        shareButton.textContent = sharing ? '공유 중지' : '화면 공유';
        shareButton.setAttribute('aria-pressed', String(sharing));
        sendMediaState();
    }, message => setConnectionStatus(message, 'error'));
    let pendingSignals = [];
    let signalTimer = null;
    const participantStates = new Map();
    const tabId = createCallId();
    const callChannel = typeof BroadcastChannel !== 'undefined'
        ? new BroadcastChannel('kwanwoo-audio-call')
        : null;

    function newResumeKey() {
        if (!window.crypto?.getRandomValues) return undefined;
        return Array.from(window.crypto.getRandomValues(new Uint8Array(32)),
            byte => byte.toString(16).padStart(2, '0')).join('');
    }

    function onStompConnected(connectedClient) {
        stompClient = connectedClient;
        if (!subscription) {
            subscription = stompClient.subscribe('/user/queue/audio-call', frame => {
                if (connectedClient !== stompClient) return;
                const callId = activeCallId;
                onSignalReceived(frame).catch(error => {
                    if (callId && callId === activeCallId) handleRtcError(error);
                });
            });
        }
        if (resumeDeadline) {
            if (Date.now() >= resumeDeadline) endCallWithMessage('통화 재연결 시간이 지났습니다.');
            else sendSignal('RESUME', {resumeKey});
        } else restoreIncomingCall().catch(() => {});
    }

    function onStompDisconnected() {
        pendingInvitation = null;
        clearTimeout(signalTimer);
        signalTimer = null;
        heldSignals.push(...pendingSignals.filter(signal => signal.callId === activeCallId && signal.targetEmail));
        pendingSignals = [];
        stompClient = null;
        subscription = null;
        if (activeCallId && joinedCall && connectedAt !== null && resumeKey) {
            if (resumeDeadline) return;
            stopKeepAlive();
            setConnectionStatus('통화 서버 재연결 중', 'recovering');
            // The server holds an active seat for 10s. Failed reconnects never extend this window.
            resumeDeadline = Date.now() + 9500;
            resumeTimer = window.setTimeout(() => endCallWithMessage('통화를 재연결하지 못했습니다.'), 9500);
        } else if (activeCallId) {
            endCallWithMessage('채팅 서버 연결이 끊어져 통화가 종료되었습니다.');
        }
    }

    function sendSignal(type, extra) {
        if (resumeDeadline && type !== 'RESUME' && type !== 'HANGUP') {
            if (extra?.targetEmail) heldSignals.push({callId: activeCallId, roomId, type, ...extra});
            return false;
        }
        if (!stompClient || !stompClient.connected) return false;
        pendingSignals.push({callId: activeCallId, roomId, type, ...extra});
        if (signalTimer === null) flushSignals();
        return true;
    }

    function flushSignals() {
        signalTimer = null;
        while (pendingSignals.length && stompClient?.connected) {
            const wait = sendChatFrame('/api/audio/signal', pendingSignals[0]);
            if (wait > 0) {
                signalTimer = setTimeout(flushSignals, wait);
                return;
            }
            pendingSignals.shift();
        }
    }

    async function startCall(video, existing = null, listenOnly = false) {
        if (activeCallId) return;
        if (!stompClient?.connected) {
            endCallWithMessage('채팅 서버에 연결되지 않았습니다.');
            return;
        }
        clearTimeout(callNoticeTimeout);
        const callId = existing ? existing.id : createCallId();
        activeCallId = callId;
        videoCall = video;
        showPanel('통화를 준비하는 중입니다.');
        setConnectionStatus('준비 중', 'connecting');
        setCallControls(false);
        try {
            if (!await prepareLocalMedia(callId, listenOnly)) return;
            joinedCall = true;
            participantStates.set(email, {name: '나', state: 'connected'});
            renderParticipants();
            showPanel(existing ? '진행 중인 통화에 연결하고 있어요.' : `${video ? '영상 통화' : '그룹 음성 통화'} 응답을 기다리는 중입니다.`);
            setConnectionStatus('응답 대기 중', 'connecting');
            setCallControls(false);
            const type = existing ? (existing.takeover ? 'TAKEOVER' : 'JOIN') : 'CALL';
            resumeKey = newResumeKey();
            if (!sendSignal(type, {video, resumeKey})) {
                endCallWithMessage('채팅 서버에 연결되지 않았습니다.');
                return;
            }
            callTimeout = window.setTimeout(() => {
                if (peerConnections.size === 0 && activeCallId) {
                    sendSignal('HANGUP');
                    endCallWithMessage('통화에 응답한 참여자가 없습니다.');
                }
            }, 30000);
        } catch (error) {
            if (callId === activeCallId) endCallWithMessage(mediaErrorMessage(error));
        }
    }

    async function acceptCall(listenOnly = false) {
        if (!activeCallId || joinedCall || acceptButton.disabled) return;
        const callId = activeCallId;
        const video = videoCall;
        acceptButton.disabled = true;
        listenButton.disabled = true;
        ringtone.stop();
        try {
            if (!await prepareLocalMedia(callId, listenOnly)) return;
            clearCallTimeout();
            acceptButton.classList.add('is-hidden');
            listenButton.classList.add('is-hidden');
            rejectButton.classList.add('is-hidden');
            hangupButton.classList.remove('is-hidden');
            statusText.innerText = `${video ? '영상 통화' : '그룹 통화'}에 연결하는 중입니다.`;
            clearInviteTimeout();
            setConnectionStatus('연결 중', 'connecting');
            joinedCall = true;
            participantStates.set(email, {name: '나', state: 'connected'});
            renderParticipants();
            setCallControls(false);
            resumeKey = newResumeKey();
            if (!sendSignal('ACCEPT', {video, resumeKey})) endCallWithMessage('채팅 서버에 연결되지 않았습니다.');
        } catch (error) {
            if (callId !== activeCallId) return;
            sendSignal('REJECT');
            endCallWithMessage(mediaErrorMessage(error));
        }
    }

    function rejectCall() {
        sendSignal('REJECT');
        ringtone.stop();
        cleanupCall();
    }

    async function onSignalReceived(frame) {
        const signal = JSON.parse(frame.body);
        if (signal.roomId !== roomId) return;
        if (signal.error) return handleSignalError(signal);

        if (signal.type === 'CALL') {
            await displayIncomingCall(signal);
            return;
        }
        if (signal.callId === pendingInvitation && ['HANGUP', 'DISCONNECTED', 'ADMIN_TERMINATED'].includes(signal.type))
            pendingInvitation = null;
        if (signal.callId !== activeCallId) return;
        if (!joinedCall && joinedCallSignals.has(signal.type)) return;

        const senderName = signal.senderName || signal.senderEmail;

        switch (signal.type) {
            case 'RESUMED': {
                if (!resumeDeadline) return;
                if (Date.now() >= resumeDeadline || !signal.joined?.some(peer => peer.email === email)) {
                    endCallWithMessage('통화 참여 정보를 확인하지 못했습니다.');
                    return;
                }
                window.clearTimeout(resumeTimer);
                resumeDeadline = 0;
                const peers = new Set(signal.joined.map(peer => peer.email));
                for (const id of peerConnections.keys()) if (!peers.has(id)) removePeer(id);
                pendingSignals.push(...heldSignals.filter(item => peers.has(item.targetEmail)));
                heldSignals = [];
                if (signalTimer === null) flushSignals();
                startKeepAlive();
                sendMediaState();
                updateGroupCallStatus();
                for (const peer of signal.joined) {
                    if (signal.callId !== activeCallId || resumeDeadline) break;
                    if (peer.email !== email && !peerConnections.has(peer.email)) {
                        await connectAcceptedPeer(peer.email, peer.name);
                    }
                }
                break;
            }
            case 'MEDIA': {
                const peer = participantStates.get(signal.senderEmail);
                if (peer && /^[01]{3}$/.test(signal.sdp)) {
                    peer.media = (signal.sdp[0] === '0' ? ' · 음소거' : '') +
                        (signal.sdp[2] === '1' ? ' · 화면 공유' : signal.sdp[1] === '1' ? ' · 영상' : '');
                    renderParticipants();
                }
                break;
            }
            case 'TRANSFERRED':
                endCallWithMessage('다른 기기에서 통화를 이어받았습니다.');
                break;
            case 'REPLACED':
            case 'REJOIN':
                removePeer(signal.senderEmail);
                await connectAcceptedPeer(signal.senderEmail, signal.senderName);
                break;
            case 'ACCEPT':
                await connectAcceptedPeer(signal.senderEmail, signal.senderName);
                break;
            case 'ACCEPTED':
                joinedCall = true;
                broadcastAcceptance();
                startKeepAlive();
                startDurationTimer();
                requestWakeLock();
                break;
            case 'REJECT':
                endCallWithMessage('통화에 참여할 수 있는 상대가 없습니다.');
                break;
            case 'PARTICIPANT_REJECTED':
                participantStates.set(signal.senderEmail, {
                    name: senderName,
                    state: 'rejected'
                });
                renderParticipants();
                statusText.innerText = `${senderName}님이 통화에 참여하지 않았습니다.`;
                break;
            case 'OFFER':
                await receiveOffer(signal.senderEmail, signal.senderName, signal.sdp);
                break;
            case 'ANSWER':
                await receiveAnswer(signal.senderEmail, signal.sdp);
                break;
            case 'ICE_CANDIDATE':
                await receiveCandidate(signal.senderEmail, signal.senderName, signal);
                break;
            case 'PARTICIPANT_LEFT':
                removePeer(signal.senderEmail, 'left');
                statusText.innerText = `${senderName}님이 그룹 통화에서 나갔습니다.`;
                updateGroupCallStatus();
                break;
            case 'HANGUP':
                endCallWithMessage('통화가 종료되었습니다.');
                break;
            case 'DISCONNECTED':
                endCallWithMessage('참여자의 연결이 끊어져 통화가 종료되었습니다.');
                break;
            case 'ADMIN_TERMINATED':
                endCallWithMessage('관리자가 통화를 종료했습니다.');
                break;
        }
    }

    function handleSignalError(signal) {
        if (signal.callId !== activeCallId) return;
        if (!signal.targetEmail) {
            endCallWithMessage(signal.error);
            return;
        }
        if (peerConnections.has(signal.targetEmail)) removePeer(signal.targetEmail, 'failed');
        statusText.innerText = signal.error;
    }

    function connectAcceptedPeer(peerEmail, peerName) {
        const name = peerName || peerEmail;
        clearCallTimeout();
        statusText.innerText = `${name}님을 연결하는 중입니다.`;
        setConnectionStatus('연결 중', 'connecting');
        participantStates.set(peerEmail, {name, state: 'connecting'});
        renderParticipants();
        return createAndSendOffer(peerEmail, peerName);
    }

    async function prepareLocalMedia(callId, listenOnly) {
        await ensureRtcConfig();
        if (callId !== activeCallId) return false;
        if (typeof RTCPeerConnection === 'undefined' || typeof MediaStream === 'undefined') {
            throw new Error('UNSUPPORTED');
        }
        const stream = await media.capture(videoCall, inputSelect.value, listenOnly);
        if (callId !== activeCallId) {
            stream.getTracks().forEach(track => track.stop());
            return false;
        }
        localStream = stream;
        const cameraTrack = stream.getVideoTracks()[0];
        if (cameraTrack) addCallVideo('나', cameraTrack, true);
        stream.getTracks().forEach(track => watchInput(stream, track));
        updateInputStatus();
        populateAudioDevices(stream).catch(() => {});
        return true;
    }

    function watchInput(stream, track) {
        track.addEventListener('ended', () => {
            if (localStream !== stream || !stream.getTracks().includes(track)) return;
            // Keep the remote tracks playing, but never keep a partial capture running.
            screen.close();
            shareButton.setAttribute('aria-pressed', 'false');
            for (const input of stream.getTracks()) {
                input.stop();
                stream.removeTrack(input);
            }
            for (const {connection} of peerConnections.values()) {
                for (const sender of connection.getSenders()) {
                    if (sender.track) sender.replaceTrack(null).catch(() => {});
                }
            }
            videoGrid.querySelector('.video-call-preview')?.closest('figure')?.remove();
            if (!videoGrid.childElementCount) {
                videoGrid.classList.add('is-hidden');
                callVisual.classList.remove('is-hidden');
            }
            updateInputStatus();
            setCallControls(connectedAt !== null);
            sendMediaState();
        }, {once: true});
    }

    function updateInputStatus() {
        const mic = localStream.getAudioTracks()[0];
        muteStatus.textContent = mic ? '내 마이크 음소거됨' : '듣기만';
        muteStatus.classList.toggle('is-hidden', Boolean(mic?.enabled));
        inputSelect.classList.toggle('is-hidden', !mic);
        deviceControls.querySelector('label[for="audio-call-input"]').classList.toggle('is-hidden', !mic);
    }

    async function restoreIncomingCall() {
        if (activeCallId || !stompClient?.connected) return;
        if (!autoAcceptCallId && (await loadDeviceAlerts()).calls !== true) return;
        const response = await fetch(
            `/api/chat/audio/incoming?roomId=${encodeURIComponent(roomId)}`,
            {credentials: 'include'}
        );
        if (response.status === 204 || !response.ok || !stompClient?.connected) return;
        await displayIncomingCall(await response.json());
    }

    async function displayIncomingCall(signal) {
        if (activeCallId || !signal || !signal.callId) return;
        pendingInvitation = signal.callId;
        if (autoAcceptCallId !== signal.callId && (await loadDeviceAlerts()).calls !== true) return;
        if (pendingInvitation !== signal.callId || activeCallId || !stompClient?.connected) return;
        pendingInvitation = null;
        window.clearTimeout(callNoticeTimeout);
        callNoticeTimeout = null;
        activeCallId = signal.callId;
        videoCall = signal.video === true;
        joinedCall = false;
        incomingCaller = signal.senderName || signal.senderEmail || '상대방';
        participantStates.set(signal.senderEmail, {name: incomingCaller, state: 'waiting'});
        renderParticipants();
        showPanel(`${incomingCaller}님의 ${videoCall ? '영상 통화' : '그룹 음성 통화'}입니다.`);
        setConnectionStatus('수신 중', 'connecting');
        acceptButton.textContent = videoCall ? '영상 통화 받기' : '받기';
        acceptButton.classList.remove('is-hidden');
        listenButton.classList.remove('is-hidden');
        rejectButton.classList.remove('is-hidden');
        ringtone.start();
        startInviteTimeout();
        if (autoAcceptCallId === signal.callId) {
            autoAcceptCallId = null;
            const url = new URL(window.location.href);
            url.searchParams.delete('acceptAudioCall');
            url.searchParams.delete('listenOnly');
            window.history.replaceState({}, '', url.pathname + url.search);
            if (!videoCall || autoListen) window.setTimeout(() => {
                if (activeCallId === signal.callId) acceptCall(autoListen);
            }, 0);
        }
    }

    async function ensureRtcConfig() {
        if (rtcConfig) return rtcConfig;
        const response = await fetch('/api/chat/audio/ice-servers', {
            credentials: 'include'
        });
        if (!response.ok) throw new Error('ICE_CONFIG');
        const data = await response.json();
        if (!Array.isArray(data.iceServers) || data.iceServers.length === 0) {
            throw new Error('ICE_CONFIG');
        }
        rtcConfig = {iceServers: data.iceServers};
        return rtcConfig;
    }

    function createPeerConnection(peerEmail, peerName, offerer) {
        const existing = peerConnections.get(peerEmail);
        if (existing) {
            if (peerName) existing.name = peerName;
            if (offerer) existing.offerer = true;
            return existing;
        }

        const connection = new RTCPeerConnection(rtcConfig);
        const metadata = {
            connection: connection,
            name: peerName || peerEmail,
            offerer: Boolean(offerer),
            pendingCandidates: [],
            failureTimeout: null
        };
        peerConnections.set(peerEmail, metadata);
        participantStates.set(peerEmail, {name: metadata.name, state: 'connecting'});
        renderParticipants();

        localStream.getTracks().forEach(track => connection.addTrack(screen.outgoing(track), localStream));
        connection.ontrack = event => {
            if (peerConnections.get(peerEmail) !== metadata) return;
            if (event.track.kind === 'video') {
                if (videoCall && !metadata.videoTile) {
                    metadata.videoTile = addCallVideo(metadata.name, event.track, false);
                }
                return;
            }
            const audio = ensureRemoteAudio(peerEmail);
            audio.srcObject = new MediaStream([event.track]);
            applyOutputDevice(audio).catch(() => {});
            playRemote(audio);
        };
        connection.onicecandidate = event => {
            if (!event.candidate || peerConnections.get(peerEmail) !== metadata) return;
            sendSignal('ICE_CANDIDATE', {
                targetEmail: peerEmail,
                candidate: event.candidate.candidate,
                sdpMid: event.candidate.sdpMid,
                sdpMLineIndex: event.candidate.sdpMLineIndex
            });
        };
        connection.onconnectionstatechange = () => {
            if (peerConnections.get(peerEmail) !== metadata) return;
            if (connection.connectionState === 'connected') {
                media.cancel(peerEmail);
                participantStates.set(peerEmail, {name: metadata.name, state: 'connected'});
                renderParticipants();
                updateGroupCallStatus();
                setCallControls(true);
                sendMediaState();
                startKeepAlive();
                startDurationTimer();
                requestWakeLock();
            } else if (['failed', 'disconnected'].includes(connection.connectionState)) {
                startPeerRecovery(peerEmail);
            }
        };
        return metadata;
    }

    function addCallVideo(name, track, local) {
        const tile = document.createElement('figure');
        tile.className = 'video-call-tile';
        const video = document.createElement('video');
        video.autoplay = true;
        video.muted = true;
        video.playsInline = true;
        if (local) video.classList.add('video-call-preview');
        video.srcObject = new MediaStream([track]);
        const label = document.createElement('figcaption');
        label.textContent = name;
        tile.append(video, label);
        videoGrid.appendChild(tile);
        videoGrid.classList.remove('is-hidden');
        callVisual.classList.add('is-hidden');
        return tile;
    }

    function ensureRemoteAudio(peerEmail) {
        let audio = Array.from(remoteAudioContainer.querySelectorAll('audio'))
            .find(item => item.dataset.peerEmail === peerEmail);
        if (audio) return audio;
        audio = document.createElement('audio');
        audio.autoplay = true;
        audio.dataset.peerEmail = peerEmail;
        remoteAudioContainer.appendChild(audio);
        return audio;
    }

    async function playRemote(audio) {
        const stream = audio.srcObject;
        try {
            await audio.play();
            if (stream === audio.srcObject) delete audio.dataset.blocked;
        } catch {
            if (stream === audio.srcObject) audio.dataset.blocked = 'true';
        }
        updatePlayButton();
    }

    function updatePlayButton() {
        playButton.classList.toggle('is-hidden', !remoteAudioContainer.querySelector('audio[data-blocked]'));
    }

    async function createAndSendOffer(peerEmail, peerName, iceRestart) {
        const metadata = createPeerConnection(peerEmail, peerName, true);
        media.prepareOffer(metadata.connection, videoCall);
        const offer = await metadata.connection.createOffer(iceRestart ? {iceRestart: true} : undefined);
        await metadata.connection.setLocalDescription(offer);
        if (peerConnections.get(peerEmail) !== metadata) return;
        sendSignal('OFFER', {targetEmail: peerEmail, sdp: offer.sdp});
    }

    async function receiveOffer(peerEmail, peerName, sdp) {
        const metadata = createPeerConnection(peerEmail, peerName, false);
        await metadata.connection.setRemoteDescription({type: 'offer', sdp: sdp});
        await flushIceCandidates(metadata);
        const answer = await metadata.connection.createAnswer();
        await metadata.connection.setLocalDescription(answer);
        if (peerConnections.get(peerEmail) !== metadata) return;
        sendSignal('ANSWER', {targetEmail: peerEmail, sdp: answer.sdp});
    }

    async function receiveAnswer(peerEmail, sdp) {
        const metadata = peerConnections.get(peerEmail);
        if (!metadata) throw new Error('연결할 통화 참여자를 찾을 수 없습니다.');
        await metadata.connection.setRemoteDescription({type: 'answer', sdp: sdp});
        await flushIceCandidates(metadata);
    }

    async function receiveCandidate(peerEmail, peerName, signal) {
        const candidate = {
            candidate: signal.candidate,
            sdpMid: signal.sdpMid,
            sdpMLineIndex: signal.sdpMLineIndex
        };
        const metadata = peerConnections.get(peerEmail);
        if (!metadata || !metadata.connection.remoteDescription) {
            const pending = metadata || createPeerConnection(peerEmail, peerName, false);
            pending.pendingCandidates.push(candidate);
            return;
        }
        await metadata.connection.addIceCandidate(candidate);
    }

    async function flushIceCandidates(metadata) {
        while (metadata.pendingCandidates.length > 0) {
            await metadata.connection.addIceCandidate(metadata.pendingCandidates.shift());
        }
    }

    function hangup() {
        if (activeCallId && (joinedCall || incomingCaller)) sendSignal(joinedCall ? 'HANGUP' : 'REJECT');
        cleanupCall();
    }

    function toggleMute() {
        if (!localStream) return;
        const audioTrack = localStream.getAudioTracks()[0];
        if (!audioTrack) return;
        audioTrack.enabled = !audioTrack.enabled;
        muteButton.innerText = audioTrack.enabled ? '음소거' : '음소거 해제';
        muteStatus.classList.toggle('is-hidden', audioTrack.enabled);
        sendMediaState();
    }

    function toggleCamera() {
        const track = localStream?.getVideoTracks()[0];
        if (!track || track.readyState === 'ended') return;
        track.enabled = !track.enabled;
        cameraButton.textContent = track.enabled ? '카메라 끄기' : '카메라 켜기';
        sendMediaState();
    }

    function sendMediaState() {
        if (!joinedCall || !localStream || !peerConnections.size) return;
        const mic = localStream.getAudioTracks().some(track => track.enabled && track.readyState !== 'ended');
        const camera = localStream.getVideoTracks().some(track => track.enabled && track.readyState !== 'ended');
        const sharing = shareButton.getAttribute('aria-pressed') === 'true';
        sendSignal('MEDIA', {sdp: [mic, camera, sharing].map(Number).join('')});
    }

    function cleanupCall(keepPanel = false) {
        window.clearTimeout(resumeTimer);
        resumeDeadline = 0;
        resumeKey = null;
        heldSignals = [];
        pendingSignals = pendingSignals.filter(signal => signal.callId !== activeCallId || ['HANGUP', 'REJECT'].includes(signal.type));
        clearCallTimeout();
        clearInviteTimeout();
        stopKeepAlive();
        stopDurationTimer();
        ringtone.stop();
        releaseWakeLock();
        window.clearTimeout(callNoticeTimeout);
        callNoticeTimeout = null;
        screen.close();
        shareButton.classList.add('is-hidden');
        shareButton.textContent = '화면 공유';
        shareButton.setAttribute('aria-pressed', 'false');
        media.close(localStream, remoteAudioContainer, videoGrid);
        videoGrid.classList.add('is-hidden');
        callVisual.classList.remove('is-hidden');
        localStream = null;
        activeCallId = null;
        videoCall = false;
        incomingCaller = '';
        joinedCall = false;
        participantStates.clear();
        renderParticipants();
        acceptButton.disabled = false;
        listenButton.disabled = false;
        cameraButton.disabled = false;
        cameraButton.textContent = '카메라 끄기';
        muteButton.innerText = '음소거';
        muteStatus.classList.add('is-hidden');
        durationText.classList.add('is-hidden');
        durationText.textContent = '00:00';
        deviceControls.classList.add('is-hidden');
        setConnectionStatus('대기 중', 'idle');
        if (!keepPanel) {
            panel.classList.add('is-hidden');
            window.callChat?.close();
        }
        [chatButton, acceptButton, listenButton, playButton, rejectButton, muteButton, cameraButton, hangupButton]
            .forEach(button => button.classList.add('is-hidden'));
        if (startButton) startButton.disabled = false;
        if (videoStartButton) videoStartButton.disabled = false;
    }

    function removePeer(peerEmail, state) {
        media.remove(peerEmail);
        Array.from(remoteAudioContainer.querySelectorAll('audio'))
            .filter(audio => audio.dataset.peerEmail === peerEmail)
            .forEach(audio => audio.remove());
        updatePlayButton();
        const current = participantStates.get(peerEmail);
        if (current) participantStates.set(peerEmail, {name: current.name, state: state || 'left'});
        renderParticipants();
    }

    function endCallWithMessage(message) {
        // Keep the current layout while the result is visible, including an open chat.
        cleanupCall(true);
        showPanel(message);
        setConnectionStatus('종료됨', 'error');
        callNoticeTimeout = window.setTimeout(cleanupCall, 3000);
    }

    function showPanel(message) {
        statusText.innerText = message;
        window.callChat?.show();
        panel.classList.remove('is-hidden');
        if (startButton) startButton.disabled = true;
        if (videoStartButton) videoStartButton.disabled = true;
        panel.classList.toggle('video-call-panel', videoCall);
        callVisual.querySelector('span').textContent = videoCall ? '영상 통화' : '음성 통화';
    }

    function setCallControls(connected) {
        chatButton.classList.toggle('is-hidden', !joinedCall);
        const hasCamera = Boolean(localStream?.getVideoTracks().length);
        muteButton.classList.toggle('is-hidden', !connected || !localStream?.getAudioTracks().length);
        shareButton.classList.toggle('is-hidden', !connected || !hasCamera || !navigator.mediaDevices?.getDisplayMedia);
        cameraButton.classList.toggle('is-hidden', !hasCamera);
        hangupButton.classList.remove('is-hidden');
    }

    function clearCallTimeout() {
        window.clearTimeout(callTimeout);
        callTimeout = null;
    }

    function startPeerRecovery(peerEmail) {
        const metadata = peerConnections.get(peerEmail);
        if (!metadata || !activeCallId) return;
        const started = media.recover(peerEmail,
            peer => createAndSendOffer(peerEmail, peer.name, true).catch(() => {}),
            () => {
                removePeer(peerEmail, 'failed');
                updateGroupCallStatus();
            });
        if (!started) return;
        participantStates.set(peerEmail, {name: metadata.name, state: 'recovering'});
        renderParticipants();
        setConnectionStatus('일부 연결 복구 중', 'recovering');
    }

    function startKeepAlive() {
        if (keepAliveInterval) return;
        keepAliveInterval = window.setInterval(() => {
            if (activeCallId && joinedCall) sendSignal('KEEP_ALIVE');
        }, 30000);
    }

    function stopKeepAlive() {
        window.clearInterval(keepAliveInterval);
        keepAliveInterval = null;
    }

    function handleRtcError(error) {
        console.error('통화 처리 오류:', error);
        if (activeCallId) sendSignal(joinedCall ? 'HANGUP' : 'REJECT');
        endCallWithMessage('연결 오류로 통화가 종료되었습니다.');
    }

    function broadcastAcceptance() {
        if (!callChannel || !activeCallId) return;
        callChannel.postMessage({type: 'ACCEPTED', callId: activeCallId, tabId: tabId});
    }

    function startInviteTimeout() {
        clearInviteTimeout();
        incomingCallTimeout = window.setTimeout(() => {
            if (!activeCallId || joinedCall) return;
            sendSignal('REJECT');
            endCallWithMessage(`${incomingCaller || '상대방'}님의 부재중 ${videoCall ? '영상 통화' : '그룹 통화'}가 있습니다.`);
        }, 30000);
    }

    function clearInviteTimeout() {
        window.clearTimeout(incomingCallTimeout);
        incomingCallTimeout = null;
    }

    function startDurationTimer() {
        if (!connectedAt) connectedAt = Date.now();
        if (durationInterval) return;
        durationText.classList.remove('is-hidden');
        updateDuration();
        durationInterval = window.setInterval(updateDuration, 1000);
    }

    function updateDuration() {
        if (!connectedAt) return;
        const seconds = Math.max(0, Math.floor((Date.now() - connectedAt) / 1000));
        const hours = Math.floor(seconds / 3600);
        const minutes = Math.floor((seconds % 3600) / 60);
        const remainingSeconds = seconds % 60;
        durationText.textContent = hours > 0
            ? `${padTime(hours)}:${padTime(minutes)}:${padTime(remainingSeconds)}`
            : `${padTime(minutes)}:${padTime(remainingSeconds)}`;
    }

    function stopDurationTimer() {
        window.clearInterval(durationInterval);
        durationInterval = null;
        connectedAt = null;
    }

    function padTime(value) {
        return String(value).padStart(2, '0');
    }

    function setConnectionStatus(label, state) {
        connectionText.textContent = state === 'connected' ? label + ' · 품질 확인' : label;
        connectionText.disabled = state !== 'connected';
        connectionText.dataset.state = state;
    }

    connectionText.addEventListener('click', async () => {
        const id = activeCallId;
        if (!id || connectionText.disabled || !joinedCall) return;
        connectionText.disabled = true;
        try {
            let rtt = 0, samples = 0, lost = 0, received = 0;
            const reports = await Promise.all(Array.from(peerConnections.values(), ({connection}) =>
                connection.getStats().catch(() => new Map())));
            for (const report of reports) {
                for (const value of report.values()) {
                    if (value.type === 'candidate-pair' && value.state === 'succeeded' && value.nominated &&
                        Number.isFinite(value.currentRoundTripTime)) {
                        rtt += value.currentRoundTripTime * 1000;
                        samples++;
                    } else if (value.type === 'inbound-rtp') {
                        lost += Math.max(0, value.packetsLost || 0);
                        received += value.packetsReceived || 0;
                    }
                }
            }
            if (activeCallId !== id) return;
            const quality = {
                rttMs: samples ? Math.round(rtt / samples) : null,
                lossPercent: lost + received ? 100 * lost / (lost + received) : null
            };
            const labels = [];
            if (quality.rttMs != null) labels.push('왕복 지연 ' + quality.rttMs + 'ms');
            if (quality.lossPercent != null) labels.push('패킷 손실 ' + quality.lossPercent.toFixed(1) + '%');
            if (!labels.length) return alert('아직 측정된 품질 정보가 없습니다.');
            if (!confirm(labels.join(' · ') + '\n이 수치만 서버로 전송해 내 통화 기록에 남길까요?')) return;
            const response = await fetch('/api/chat/client/calls/' + encodeURIComponent(id), {
                method: 'PATCH', headers: {'Content-Type': 'application/json'}, redirect: 'error',
                body: JSON.stringify(quality)
            });
            if (!response.ok) throw new Error();
            if (activeCallId === id) connectionText.textContent = '기록 완료 · 품질 확인';
        } catch {
            alert('통화 품질을 확인하거나 저장하지 못했습니다.');
        } finally {
            connectionText.disabled = connectionText.dataset.state !== 'connected';
        }
    });

    function updateGroupCallStatus() {
        const connectedPeers = Array.from(peerConnections.values())
            .filter(metadata => metadata.connection.connectionState === 'connected').length;
        if (connectedPeers > 0) {
            statusText.innerText = `${connectedPeers + 1}명이 ${videoCall ? '영상 통화' : '그룹 통화'} 중`;
            setConnectionStatus('연결됨', 'connected');
            return;
        }
        statusText.innerText = '다른 참여자의 연결을 기다리는 중입니다.';
        setConnectionStatus('연결 대기 중', 'connecting');
    }

    function renderParticipants() {
        participantList.replaceChildren();
        participantStates.forEach((participant, participantEmail) => {
            const item = document.createElement('span');
            item.className = 'audio-call-participant';
            item.dataset.state = participant.state;
            item.textContent = participantEmail === email ? '나' : participant.name + (participant.media || '');
            participantList.appendChild(item);
        });
        participantList.classList.toggle('is-hidden', participantStates.size === 0);
    }

    async function populateAudioDevices(stream) {
        if (!navigator.mediaDevices || !navigator.mediaDevices.enumerateDevices) return;
        const devices = await navigator.mediaDevices.enumerateDevices();
        if (stream !== localStream) return;
        fillDeviceSelect(inputSelect, devices.filter(device => device.kind === 'audioinput'), '마이크');
        const supportsSink = typeof HTMLMediaElement !== 'undefined'
            && typeof HTMLMediaElement.prototype.setSinkId === 'function';
        if (supportsSink) {
            fillDeviceSelect(outputSelect, devices.filter(device => device.kind === 'audiooutput'), '스피커');
        } else {
            outputSelect.disabled = true;
            outputSelect.innerHTML = '<option>시스템 기본 스피커</option>';
        }
        deviceControls.classList.remove('is-hidden');
    }

    function fillDeviceSelect(select, devices, fallbackLabel) {
        const previous = select.value;
        select.innerHTML = '';
        devices.forEach((device, index) => {
            const option = document.createElement('option');
            option.value = device.deviceId;
            option.textContent = device.label || `${fallbackLabel} ${index + 1}`;
            select.appendChild(option);
        });
        if (devices.some(device => device.deviceId === previous)) select.value = previous;
    }

    async function changeInputDevice() {
        if (!inputSelect.value || !navigator.mediaDevices || !localStream) return;
        const currentStream = localStream;
        const oldTrack = currentStream.getAudioTracks()[0];
        if (!oldTrack) return;
        const stream = await navigator.mediaDevices.getUserMedia({
            audio: {deviceId: {exact: inputSelect.value}},
            video: false
        });
        const newTrack = stream.getAudioTracks()[0];
        if (currentStream !== localStream || oldTrack.readyState === 'ended') {
            newTrack.stop();
            return;
        }
        try {
            newTrack.enabled = oldTrack.enabled;
            const senders = Array.from(peerConnections.values()).flatMap(({connection}) =>
                connection.getSenders().filter(sender => sender.track === oldTrack));
            currentStream.removeTrack(oldTrack);
            currentStream.addTrack(newTrack);
            watchInput(currentStream, newTrack);
            await Promise.all(senders.map(sender => sender.replaceTrack(newTrack)));
        } finally {
            oldTrack.stop();
        }
    }

    async function applyOutputDevice(audio) {
        if (typeof audio.setSinkId !== 'function' || !outputSelect.value) return;
        await audio.setSinkId(outputSelect.value);
    }

    async function changeOutputDevice() {
        const audios = remoteAudioContainer.querySelectorAll('audio');
        await Promise.all(Array.from(audios).map(applyOutputDevice));
    }

    async function requestWakeLock() {
        if (!('wakeLock' in navigator) || document.visibilityState !== 'visible' || wakeLock) return;
        try {
            wakeLock = await navigator.wakeLock.request('screen');
            wakeLock.addEventListener('release', () => { wakeLock = null; });
        } catch (error) {
            wakeLock = null;
        }
    }

    function releaseWakeLock() {
        if (wakeLock) wakeLock.release().catch(() => {});
        wakeLock = null;
    }

    function createCallId() {
        if (window.crypto && window.crypto.randomUUID) return window.crypto.randomUUID();
        return `${Date.now()}-${Math.random().toString(16).slice(2)}`;
    }

    function mediaErrorMessage(error) {
        if (error.message === 'ICE_CONFIG') return '통화 서버 설정을 불러올 수 없습니다.';
        if (error.message === 'UNSUPPORTED') return '이 환경에서는 통화를 시작할 수 없습니다. HTTPS 또는 localhost에서 지원 브라우저를 이용해 주세요.';
        return '통화를 시작할 수 없습니다.';
    }

    if (startButton) startButton.addEventListener('click', () => startCall(false));
    if (videoStartButton) videoStartButton.addEventListener('click', () => startCall(true));
    chatButton.addEventListener('click', () => {
        if (joinedCall) window.callChat?.toggle();
    });
    acceptButton.addEventListener('click', () => acceptCall());
    listenButton.addEventListener('click', () => acceptCall(true));
    playButton.addEventListener('click', () => remoteAudioContainer.querySelectorAll('audio[data-blocked]').forEach(playRemote));
    rejectButton.addEventListener('click', rejectCall);
    muteButton.addEventListener('click', toggleMute);
    cameraButton.addEventListener('click', toggleCamera);
    shareButton.addEventListener('click', () => {
        const camera = localStream?.getVideoTracks()[0];
        if (videoCall && camera) screen.toggle(camera);
    });
    hangupButton.addEventListener('click', hangup);
    inputSelect.addEventListener('change', async () => {
        const callId = activeCallId;
        inputSelect.disabled = true;
        try {
            await changeInputDevice();
        } catch (error) {
            if (callId && callId === activeCallId) setConnectionStatus('마이크 변경 실패', 'error');
        } finally {
            inputSelect.disabled = false;
        }
    });
    outputSelect.addEventListener('change', () => changeOutputDevice().catch(() => {
        setConnectionStatus('스피커 변경 실패', 'error');
    }));
    if (callChannel) {
        callChannel.onmessage = event => {
            const message = event.data || {};
            if (message.type !== 'ACCEPTED' || message.tabId === tabId
                    || message.callId !== activeCallId) return;
            cleanupCall();
        };
    }
    document.addEventListener('visibilitychange', () => {
        if (document.visibilityState !== 'visible' || !activeCallId) return;
        remoteAudioContainer.querySelectorAll('audio').forEach(playRemote);
        peerConnections.forEach((metadata, peerEmail) => {
            if (['failed', 'disconnected'].includes(metadata.connection.connectionState)) {
                startPeerRecovery(peerEmail);
            }
        });
        if (Array.from(peerConnections.values())
                .some(metadata => metadata.connection.connectionState === 'connected')) requestWakeLock();
    });
    window.addEventListener('pagehide', event => {
        if (event.persisted && !videoCall) {
            releaseWakeLock();
            return;
        }
        hangup();
        if (callChannel && !event.persisted) callChannel.close();
    });

    window.audioCallClient = {
        taken(id) {
            if (pendingInvitation === id) pendingInvitation = null;
            if (activeCallId === id && incomingCaller && !joinedCall) cleanupCall();
        },
        join(call, listenOnly = false) {
            if (activeCallId === call.id && !joinedCall && incomingCaller) {
                if (!call.takeover) return acceptCall(listenOnly);
                cleanupCall();
            }
            if (activeCallId) return;
            return startCall(call.video, call, listenOnly);
        },
        busy: id => !!activeCallId && (joinedCall || !incomingCaller || activeCallId !== id),
        onStompConnected: onStompConnected,
        onStompDisconnected: onStompDisconnected,
        onRateLimit: message => setConnectionStatus(message, 'error')
    };
    if (typeof client !== 'undefined' && client.connected) onStompConnected(client);
})();
