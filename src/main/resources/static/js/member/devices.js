(() => {
    const list = document.getElementById('device-list');
    const status = document.getElementById('device-status');
    const preview = document.getElementById('push-preview');
    const previewStatus = document.getElementById('push-preview-status');

    async function load() {
        try {
            const response = await fetch('/api/member/devices', {cache: 'no-store'});
            if (!response.ok) throw new Error();
            const devices = await response.json();
            list.replaceChildren();
            status.textContent = devices.length ? '' : '표시할 기기가 없습니다. 다시 로그인하면 이 기기가 표시됩니다.';
            for (const device of devices) {
                const row = document.createElement('li');
                row.className = 'list-group-item d-flex flex-wrap justify-content-between';
                const text = document.createElement('span');
                const time = device.lastSeenAt ? new Date(device.lastSeenAt).toLocaleString('ko-KR') : '';
                text.textContent = [device.client === 'MOBILE' ? '모바일 앱' : '웹 브라우저',
                    device.current ? '지금 사용 중' : '', device.ipAddress, time].filter(Boolean).join(' · ');
                const revoke = document.createElement('button');
                revoke.type = 'button';
                revoke.className = 'btn btn-outline-danger btn-sm';
                revoke.textContent = '로그아웃';
                revoke.addEventListener('click', async () => {
                    if (!window.confirm('이 기기를 로그아웃할까요?')) return;
                    revoke.disabled = true;
                    try {
                        const deleted = await fetch('/api/member/devices/' + encodeURIComponent(device.id), {method: 'DELETE'});
                        if (!deleted.ok) throw new Error();
                        if (device.current) window.location.href = '/member/login';
                        else await load();
                    } catch (error) {
                        status.textContent = '기기 로그아웃에 실패했습니다.';
                        revoke.disabled = false;
                    }
                });
                row.append(text, revoke);
                list.append(row);
            }
        } catch (error) {
            status.textContent = '로그인 기기 목록을 불러오지 못했습니다.';
        }
    }

    async function setPreview(enabled) {
        preview.disabled = true;
        try {
            const options = enabled === undefined ? {cache: 'no-store'} : {
                method: 'PUT', headers: {'Content-Type': 'application/json'}, body: JSON.stringify({enabled}),
            };
            const response = await fetch('/api/mobile/push/preview', options);
            if (!response.ok) throw new Error();
            preview.checked = (await response.json()).enabled;
            previewStatus.textContent = '';
        } catch (error) {
            if (enabled !== undefined) preview.checked = !enabled;
            previewStatus.textContent = '푸시 설정을 불러오거나 저장하지 못했습니다.';
        } finally {
            preview.disabled = false;
        }
    }

    preview.addEventListener('change', () => setPreview(preview.checked));
    load();
    setPreview();
})();
