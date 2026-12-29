(() => {
    const form = document.getElementById('chat-device-settings');
    const status = document.getElementById('chat-device-status');
    const list = document.getElementById('chat-device-list');
    let visible;
    let refreshing = false;
    let saving = false;

    async function register(settings = {}) {
        const response = await fetch('/api/chat/client/devices', {
            method: 'PUT', cache: 'no-store', redirect: 'error',
            headers: {'Content-Type': 'application/json', 'X-Chat-Platform': 'WEB'},
            body: JSON.stringify({os: '브라우저', ...settings})
        });
        if (!response.ok) throw new Error('기기 설정을 확인할 수 없어요. 다시 시도해 주세요.');
        const devices = await response.json();
        const current = devices.find(device => device.current);
        if (!current) throw new Error('현재 기기를 확인할 수 없어요.');
        useDeviceAlerts(current);
        visible = current.online;
        if (form) {
            list.replaceChildren(...devices.map(device => {
                const line = document.createElement('div');
                const date = new Date(device.seenAt).toLocaleString('ko-KR');
                line.textContent = [device.label, device.platform, device.current ? '현재 기기' : date].join(' · ');
                return line;
            }));
        }
        return current;
    }

    async function refresh() {
        if (saving || refreshing || document.hidden) return;
        refreshing = true;
        try {
            // The directory manages device settings even when presence sharing is off.
            if (!form && !visible) {
                visible = (await loadDeviceAlerts()).online;
                if (visible !== true) return;
            }
            if (document.hidden) return;
            const device = await register();
            if (!form || !form.hidden) return;
            form.elements.label.value = device.label === 'WEB' ? '내 브라우저' : device.label;
            form.elements.messages.checked = device.messages;
            form.elements.calls.checked = device.calls;
            form.elements.online.checked = device.online;
            form.hidden = false;
            status.textContent = '';
        } catch (error) { if (status) status.textContent = error.message; }
        finally { refreshing = false; }
    }
    if (form) {
        document.getElementById('chat-devices').addEventListener('toggle', event => {
            if (event.target.open && form.hidden) refresh();
        });
        form.onsubmit = async event => {
            event.preventDefault();
            if (saving) return;
            const {label, messages, calls, online} = form.elements;
            if (!label.value.trim()) {
                status.textContent = '이름을 입력해 주세요.';
                return;
            }
            const settings = {label: label.value.trim(), messages: messages.checked, calls: calls.checked, online: online.checked};
            saving = true;
            form.querySelector('button').disabled = true;
            try {
                await register(settings);
                status.textContent = '저장했어요.';
                // Invalidate other open tabs without sharing session data or settings.
                try { localStorage.setItem('study.chat.alert.changed', String(Date.now())); } catch {}
            } catch (error) { status.textContent = error.message; }
            finally { saving = false; form.querySelector('button').disabled = false; }
        };
    }
    // Only opted-in devices send heartbeats, and only on visible pages.
    window.addEventListener('storage', event => {
        if (event.key === 'study.chat.alert.changed') {
            visible = undefined;
            // Let the shared alert listener invalidate its cache first.
            setTimeout(refresh, 0);
        }
    });
    refresh();
    setInterval(() => { if (visible !== false) refresh(); }, 45000);
    document.addEventListener('visibilitychange', () => { if (!document.hidden) refresh(); });
})();
