function callMedia(peers) {
    async function capture(video, deviceId, listenOnly) {
        if (listenOnly || !navigator.mediaDevices?.getUserMedia) return new MediaStream();
        let stream;
        try {
            stream = await navigator.mediaDevices.getUserMedia({
                audio: deviceId ? {deviceId: {exact: deviceId}} : true,
                video: video ? {facingMode: 'user', width: {ideal: 640}, height: {ideal: 480}} : false
            });
        } catch {
            // Don't retry an individual device after the combined permission request failed.
            return new MediaStream();
        }
        const live = track => track.readyState !== 'ended';
        if (stream.getAudioTracks().some(live) && (!video || stream.getVideoTracks().some(live))) return stream;
        stream.getTracks().forEach(track => track.stop());
        return new MediaStream();
    }

    function prepareOffer(connection, video) {
        // Answers reuse the remote offer's media sections. ICE restarts reuse our existing ones.
        const existing = connection.getTransceivers();
        for (const kind of video ? ['audio', 'video'] : ['audio']) {
            if (!existing.some(item => item.receiver.track.kind === kind)) {
                connection.addTransceiver(kind, {direction: 'recvonly'});
            }
        }
    }

    function cancel(email) {
        const peer = peers.get(email);
        if (!peer || peer.failureTimeout == null) return;
        window.clearTimeout(peer.failureTimeout);
        peer.failureTimeout = null;
    }

    function remove(email) {
        const peer = peers.get(email);
        if (!peer) return;
        cancel(email);
        // Invalidate the identity check before close can fire further connection events.
        peers.delete(email);
        peer.videoTile?.remove();
        peer.connection.close();
    }

    function close(stream, ...containers) {
        for (const email of [...peers.keys()]) remove(email);
        stream?.getTracks().forEach(track => track.stop());
        for (const container of containers) {
            container.querySelectorAll('audio, video').forEach(element => { element.srcObject = null; });
            container.replaceChildren();
        }
    }

    function recover(email, restart, failed) {
        const peer = peers.get(email);
        if (!peer || peer.failureTimeout != null) return false;
        peer.failureTimeout = window.setTimeout(() => {
            if (peers.get(email) !== peer) return;
            peer.failureTimeout = null;
            if (peer.connection.connectionState !== 'connected') failed();
        }, 10000);
        if (peer.offerer) restart(peer);
        return true;
    }

    return {capture, prepareOffer, close, remove, recover, cancel};
}
