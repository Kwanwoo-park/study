// Share video only. The microphone and the camera's own enabled flag stay untouched.
function callScreenShare(peers, capture, preview, failed) {
    let active;
    function replace(track) {
        const tasks = [];
        for (const {connection} of peers.values()) {
            for (const sender of connection.getSenders()) {
                if (sender.track?.kind === 'video') tasks.push(sender.replaceTrack(track));
            }
        }
        return Promise.allSettled(tasks);
    }
    function close() {
        const session = active;
        active = null;
        session?.track?.stop();
    }
    async function stop(session) {
        if (session !== active || session.stopping) return;
        session.stopping = true;
        session.track.stop();
        preview(session.camera, false);
        await session.switching;
        if (active !== session) return;
        const results = await replace(session.camera);
        if (active !== session) return;
        active = null;
        if (results.some(r => r.status === 'rejected')) failed('카메라 전환 실패 · 다시 연결해 주세요.');
    }
    async function toggle(camera) {
        if (active) return active.track && stop(active);
        const session = active = {camera};
        try {
            const stream = await capture({video: true, audio: false});
            const [track] = stream.getVideoTracks();
            if (!track || active !== session || track.readyState === 'ended') {
                stream.getTracks().forEach(t => t.stop());
                if (active === session) active = null;
                return;
            }
            session.track = track;
            track.addEventListener('ended', () => stop(session), {once: true});
            preview(track, true);
            session.switching = replace(track);
            const results = await session.switching;
            if (active === session && !session.stopping && results.some(r => r.status === 'rejected')) {
                failed('일부 참가자에게 화면을 공유할 수 없어 공유를 중단했습니다.');
                await stop(session);
            }
        } catch (error) {
            if (active !== session) return;
            if (session.track) await stop(session);
            else active = null;
            if (error.name !== 'NotAllowedError' && error.name !== 'AbortError') failed('화면을 공유할 수 없습니다.');
        }
    }
    return {toggle, close, outgoing: track => track.kind === 'video' && active?.track && !active.stopping ? active.track : track};
}
