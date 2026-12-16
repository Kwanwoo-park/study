function callMedia(peers) {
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

    return {close, remove, recover, cancel};
}
