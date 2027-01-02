function callMedia(peers) {
    function audioConstraints(deviceId) {
        return deviceId ? {deviceId: {exact: deviceId}} : true;
    }

    async function capture(video, deviceId, listenOnly) {
        if (listenOnly || !navigator.mediaDevices?.getUserMedia) return new MediaStream();
        let stream;
        try {
            stream = await navigator.mediaDevices.getUserMedia({
                audio: audioConstraints(deviceId),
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

    function senders() {
        return Array.from(peers.values()).flatMap(({connection}) => connection.getSenders());
    }

    // Permission can complete after hangup or after the original track has ended.
    async function changeMicrophone(deviceId, currentStream, watchInput) {
        const stream = currentStream();
        const previous = stream?.getAudioTracks()[0];
        if (!deviceId || !navigator.mediaDevices || !previous) return;
        const input = await navigator.mediaDevices.getUserMedia({audio: audioConstraints(deviceId), video: false});
        const next = input.getAudioTracks()[0];
        if (stream !== currentStream() || previous.readyState === 'ended') {
            next.stop();
            return;
        }
        try {
            next.enabled = previous.enabled;
            const microphones = senders().filter(sender => sender.track === previous);
            stream.removeTrack(previous);
            stream.addTrack(next);
            watchInput(stream, next);
            await Promise.all(microphones.map(sender => sender.replaceTrack(next)));
        } finally {
            previous.stop();
        }
    }

    // Stop a partial capture without tearing down remote playback or peer connections.
    function stopCapture(stream) {
        for (const input of stream.getTracks()) {
            input.stop();
            stream.removeTrack(input);
        }
        for (const sender of senders()) {
            if (sender.track) sender.replaceTrack(null).catch(() => {});
        }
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

    // Signaling may deliver ICE candidates before the remote offer or answer.
    function addCandidate({connection, pendingCandidates}, candidate) {
        if (connection.remoteDescription) return connection.addIceCandidate(candidate);
        pendingCandidates.push(candidate);
    }

    async function setRemote({connection, pendingCandidates}, type, sdp) {
        await connection.setRemoteDescription({type, sdp});
        while (pendingCandidates.length) {
            await connection.addIceCandidate(pendingCandidates.shift());
        }
    }

    function connectedCount() {
        return Array.from(peers.values()).filter(peer => peer.connection.connectionState === 'connected').length;
    }

    async function measureQuality() {
        const reports = await Promise.all(Array.from(peers.values(), ({connection}) =>
            connection.getStats().catch(() => new Map())));
        let rtt = 0, samples = 0, lost = 0, received = 0;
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
        return {
            rttMs: samples ? Math.round(rtt / samples) : null,
            lossPercent: lost + received ? 100 * lost / (lost + received) : null
        };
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

    return {
        capture, changeMicrophone, stopCapture, prepareOffer, addCandidate, setRemote,
        connectedCount, measureQuality, close, remove, recover, cancel,
    };
}
