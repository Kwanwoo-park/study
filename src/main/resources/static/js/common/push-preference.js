function bindPushPreference({toggle, status, path, errorMessage}) {
    let pending = false;

    async function sync(enabled) {
        if (pending) return;
        pending = true;
        toggle.disabled = true;
        try {
            const options = enabled === undefined ? {cache: 'no-store'} : {method: 'PUT', jsonBody: {enabled}};
            const settings = await StudyClient.json('/api/mobile/push/' + path, options);
            toggle.checked = settings.enabled;
            status.textContent = '';
        } catch {
            if (enabled !== undefined) toggle.checked = !enabled;
            status.textContent = errorMessage;
        } finally {
            pending = false;
            toggle.disabled = false;
        }
    }

    toggle.addEventListener('change', () => sync(toggle.checked));
    return () => sync();
}
