export function rooftopVoice(send) {
    const join = document.getElementById('voice-join');
    const listen = document.getElementById('voice-listen');
    const mute = document.getElementById('voice-mute');
    const replay = document.getElementById('voice-play');
    const status = document.getElementById('voice-status');
    const audio = document.getElementById('voice-audio');
    const supported = Boolean(window.RTCPeerConnection);
    const peers = new Map();
    const earlyOffers = new Map();
    let self, session, round = 0;
    let members = new Set();
    let notice = '';
    let outbox = [], retry, blockedUntil = 0;

    function render() {
        const active = Boolean(session?.joined);
        const connections = [...peers.values()];
        join.disabled = !self || !supported;
        listen.disabled = join.disabled;
        listen.hidden = Boolean(session);
        join.classList.toggle('in-voice', Boolean(session));
        join.textContent = active ? '음성 나가기' : session ? '참여 취소' : '음성 참여';
        mute.hidden = !active || !session.stream;
        mute.setAttribute('aria-pressed', String(Boolean(session?.muted)));
        replay.hidden = !connections.some(peer => peer.blocked);
        let message = notice;
        if (!self) message = '';
        else if (!supported) message = '이 브라우저에서 음성 채팅을 지원하지 않아요.';
        else if (session && !active) message = session.checkingMic ? '마이크 권한 확인 중…' : '음성 채팅에 연결 중…';
        else if (active) {
            const connected = connections.filter(peer => peer.pc.connectionState === 'connected').length;
            message = connections.length ? `참여 ${members.size}명 · 연결 중` : '다른 참여자를 기다리고 있어요.';
            if (connected) message = `참여 ${members.size}명 · ${connected}명과 연결됨`;
            const failed = connections.filter(peer => peer.failed).length;
            if (failed) {
                if (failed === connections.length) message = '음성 연결에 실패했어요. 다시 참여해 주세요.';
                else message += ' · 일부 상대와 연결하지 못했어요.';
            }
            if (!session.stream) message += ' · 듣기만';
            else if (session.muted) message += ' · 내 마이크 꺼짐';
        } else if (!message) message = members.size ? `참여 중 ${members.size}명` : '참여자 없음';
        if (status.textContent !== message) status.textContent = message;
    }

    // Game input and voice setup share the same socket and its message budget.
    function enqueue(type, data) {
        outbox.push({type, data});
        flush();
    }
    function flush() {
        clearTimeout(retry);
        while (outbox.length) {
            const {type, data} = outbox[0];
            const delay = blockedUntil - performance.now();
            if (type !== 'voiceLeave' && delay > 0) {
                retry = setTimeout(flush, delay);
                return;
            }
            if (!send(type, data)) {
                retry = setTimeout(flush, 300);
                return;
            }
            if (type === 'voiceJoin' && session?.round === data.round) session.announced = true;
            outbox.shift();
        }
    }

    async function requestMic(call) {
        let stream;
        try {
            stream = await navigator.mediaDevices.getUserMedia({audio: true, video: false});
        } catch {
            return; // A denied or unavailable microphone still allows playback.
        }
        const track = stream.getAudioTracks()[0];
        if (session !== call || !track || track.readyState === 'ended') {
            stream.getTracks().forEach(item => item.stop());
            return;
        }
        call.stream = stream;
        track.addEventListener('ended', () => {
            if (session !== call) return;
            call.stream = null;
            call.muted = false;
            render();
        });
    }

    async function start(useMic) {
        if (!self || !supported || session) return;
        const call = {round: ++round, id: self + '.' + round, abort: new AbortController(), muted: false};
        call.checkingMic = useMic && Boolean(navigator.mediaDevices?.getUserMedia);
        session = call;
        notice = '';
        render();
        try {
            if (call.checkingMic) {
                await requestMic(call);
                if (session !== call) return;
                call.checkingMic = false;
                render();
            }
            const response = await fetch('/api/chat/audio/ice-servers', {
                credentials: 'same-origin', cache: 'no-store', signal: call.abort.signal,
            });
            if (!response.ok) throw new Error();
            const {iceServers} = await response.json();
            if (session !== call) return;
            if (!Array.isArray(iceServers) || !iceServers.length) throw new Error();
            call.config = {iceServers};
            enqueue('voiceJoin', {round: call.round});
        } catch {
            if (session !== call) return;
            leave('음성 채팅에 연결하지 못했어요. 다시 참여해 주세요.');
        }
    }

    function leave(message = '', notify = true) {
        const call = session;
        session = null;
        if (call) {
            call.abort.abort();
            call.stream?.getTracks().forEach(track => track.stop());
            outbox = outbox.filter(packet => packet.data.round !== call.round);
            for (const peer of peers.values()) removePeer(peer);
            earlyOffers.clear();
            if (notify && call.announced) enqueue('voiceLeave', {round: call.round});
        }
        notice = message;
        render();
    }

    function removePeer(peer) {
        peers.delete(peer.id);
        closePeer(peer);
    }

    function closePeer(peer) {
        outbox = outbox.filter(packet => packet.data.to !== peer.id);
        clearTimeout(peer.iceTimer);
        peer.pc.close();
        if (peer.audio) {
            peer.audio.pause();
            peer.audio.srcObject = null;
            peer.audio.remove();
            peer.audio = null;
        }
        peer.blocked = false;
    }

    function isLive(peer) {
        return peers.get(peer.id) === peer && !peer.failed;
    }

    async function play(peer) {
        const element = peer.audio;
        let blocked = false;
        try {
            await element.play();
        } catch {
            blocked = true;
        }
        if (isLive(peer) && peer.audio === element) {
            peer.blocked = blocked;
            render();
        }
    }

    function addPeer(id) {
        const pc = new RTCPeerConnection(session.config);
        const peer = {id, pc};
        peers.set(id, peer);
        pc.ontrack = ({track}) => {
            if (!isLive(peer) || track.kind !== 'audio') return;
            const element = document.createElement('audio');
            element.autoplay = true;
            element.srcObject = new MediaStream([track]);
            audio.append(element);
            peer.audio = element;
            play(peer);
        };
        pc.onconnectionstatechange = () => {
            if (isLive(peer)) {
                if (pc.connectionState === 'failed') failPeer(peer);
                else render();
            }
        };
        pc.onicegatheringstatechange = () => {
            if (pc.iceGatheringState === 'complete') publish(peer);
        };
        const stream = session.stream;
        if (stream) pc.addTrack(stream.getAudioTracks()[0], stream);
        // An answer reuses the incoming offer's audio section. Only the offerer needs to create one.
        else if (session.id < id) pc.addTransceiver('audio', {direction: 'recvonly'});
        return peer;
    }

    function failPeer(peer) {
        if (!isLive(peer)) return;
        peer.failed = true;
        closePeer(peer);
        render();
    }

    // Send one description with its gathered candidates per peer and negotiation direction.
    function publish(peer) {
        if (!isLive(peer) || peer.published) return;
        const desc = peer.pc.localDescription;
        if (!desc) return;
        if (!/^a=candidate:/m.test(desc.sdp)) {
            failPeer(peer);
            return;
        }
        clearTimeout(peer.iceTimer);
        peer.published = true;
        enqueue('voiceSignal', {round: session.round, to: peer.id, kind: desc.type, sdp: desc.sdp});
    }

    async function negotiate(peer, remote) {
        const pc = peer.pc;
        try {
            if (remote) await pc.setRemoteDescription(remote);
            if (!isLive(peer) || remote?.type === 'answer') return;
            const local = remote ? await pc.createAnswer() : await pc.createOffer();
            await pc.setLocalDescription(local);
            if (!isLive(peer) || peer.published) return;
            if (pc.iceGatheringState === 'complete') publish(peer);
            else peer.iceTimer = setTimeout(() => publish(peer), 15_000);
        } catch {
            failPeer(peer);
        }
    }

    function receiveSignal(data) {
        if (!session?.announced || data.to !== session.id) return;
        // Both ends use the enrollment IDs to agree who offers, including simultaneous joins.
        const expectsOffer = data.from < session.id;
        if (data.kind !== (expectsOffer ? 'offer' : 'answer')) return;
        const peer = peers.get(data.from);
        if (!peer) {
            // A targeted offer can arrive just before the roster frame announcing its sender.
            if (expectsOffer) {
                if (earlyOffers.size >= 8) earlyOffers.delete(earlyOffers.keys().next().value);
                earlyOffers.set(data.from, data);
            }
            return;
        }
        if (peer.received || !isLive(peer)) return;
        peer.received = true;
        negotiate(peer, {type: data.kind, sdp: data.sdp});
    }

    function retrySignal({round, action, to, retryAfter}) {
        if (session?.round !== round) return;
        blockedUntil = Math.max(blockedUntil, performance.now() + Number(retryAfter) * 1000 + 50);
        if (action === 'voiceJoin' && !session.joined) enqueue(action, {round});
        if (action === 'voiceSignal') {
            const peer = peers.get(to);
            const desc = peer?.pc.localDescription;
            if (desc && isLive(peer)) enqueue(action, {round, to, kind: desc.type, sdp: desc.sdp});
        }
    }

    function roster(players) {
        const ids = players.map(player => player.voiceId).filter(Boolean);
        if (ids.length === members.size && ids.every(id => members.has(id))) return;
        members = new Set(ids);
        if (session?.announced && members.has(session.id)) {
            session.joined = true;
            for (const peer of peers.values()) {
                if (!members.has(peer.id)) removePeer(peer);
            }
            for (const id of ids) {
                if (id === session.id || peers.has(id)) continue;
                try {
                    const peer = addPeer(id);
                    if (session.id < id) negotiate(peer);
                    else if (earlyOffers.has(id)) receiveSignal(earlyOffers.get(id));
                    earlyOffers.delete(id);
                } catch {
                    leave('음성 연결을 열 수 없어요. 다시 참여해 주세요.');
                    return;
                }
            }
        } else if (session?.joined) {
            leave('음성 연결이 종료됐어요. 다시 참여해 주세요.', false);
            return;
        }
        render();
    }

    join.addEventListener('click', () => { if (session) leave(); else start(true); });
    listen.addEventListener('click', () => start(false));
    mute.addEventListener('click', () => {
        if (!session?.joined || !session.stream) return;
        session.muted = !session.muted;
        session.stream.getAudioTracks().forEach(track => { track.enabled = !session.muted; });
        render();
    });
    replay.addEventListener('click', () => {
        for (const peer of peers.values()) if (peer.blocked) play(peer);
    });
    return {
        connect(id) { self = id; render(); },
        disconnect() {
            self = null;
            clearTimeout(retry);
            blockedUntil = 0;
            outbox = [];
            members.clear();
            leave('', false);
        },
        roster, signal: receiveSignal, retry: retrySignal,
        error(data) { if (session?.round === data.round) leave(data.message, false); },
    };
}
