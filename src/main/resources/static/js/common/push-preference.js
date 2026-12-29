function bindPushPreference({toggle, status, path, errorMessage}) {
    let pending = false;

    async function sync(enabled) {
        if (pending) return;
        pending = true;
        toggle.disabled = true;
        try {
            const options = enabled === undefined ? {cache: 'no-store'} : {
                method: 'PUT', headers: {'Content-Type': 'application/json'}, body: JSON.stringify({enabled}),
            };
            const response = await fetch('/api/mobile/push/' + path, options);
            if (!response.ok) throw new Error();
            toggle.checked = (await response.json()).enabled;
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
