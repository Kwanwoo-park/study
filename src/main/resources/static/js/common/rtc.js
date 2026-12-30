(() => {
    // The calling page owns the lifetime of this configuration and any pending request.
    async function loadConfig(options) {
        const response = await StudyClient.request('/api/chat/audio/ice-servers', options);
        if (!response.ok) throw new Error('ICE_CONFIG');
        const {iceServers} = await response.json();
        if (!Array.isArray(iceServers) || !iceServers.length) throw new Error('ICE_CONFIG');
        return {iceServers};
    }

    globalThis.StudyRTC = Object.freeze({loadConfig});
})();
