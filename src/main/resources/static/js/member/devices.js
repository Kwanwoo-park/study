(() => {
    const list = document.getElementById('device-list');
    const status = document.getElementById('device-status');
    const loadPreview = bindPushPreference({
        toggle: document.getElementById('push-preview'),
        status: document.getElementById('push-preview-status'),
        path: 'preview',
        errorMessage: '푸시 설정을 불러오거나 저장하지 못했습니다.',
    });

    const endpoint = '/api/member/devices';

    async function revoke(device, button) {
        if (button.disabled || !window.confirm('이 기기를 로그아웃할까요?')) return;
        button.disabled = true;
        try {
            const response = await StudyClient.request(endpoint + '/' + encodeURIComponent(device.id), {method: 'DELETE'});
            if (!response.ok) throw new Error();
            if (device.current) window.location.href = '/member/login';
            else await load();
        } catch {
            status.textContent = '기기 로그아웃에 실패했습니다.';
            button.disabled = false;
        }
    }

    function deviceRow(device) {
        const {el} = StudyUI;
        const time = device.lastSeenAt ? new Date(device.lastSeenAt).toLocaleString('ko-KR') : '';
        const label = [device.client === 'MOBILE' ? '모바일 앱' : '웹 브라우저',
            device.current ? '지금 사용 중' : '', device.ipAddress, time].filter(Boolean).join(' · ');
        const button = el('button', {type: 'button', class: 'btn btn-outline-danger btn-sm',
            onclick: event => revoke(device, event.currentTarget)}, '로그아웃');
        return el('li', {class: 'list-group-item d-flex flex-wrap justify-content-between'}, el('span', {}, label), button);
    }

    async function load() {
        try {
            const devices = await StudyClient.json(endpoint, {cache: 'no-store'});
            list.replaceChildren(...devices.map(deviceRow));
            status.textContent = devices.length ? '' : '표시할 기기가 없습니다. 다시 로그인하면 이 기기가 표시됩니다.';
        } catch {
            status.textContent = '로그인 기기 목록을 불러오지 못했습니다.';
        }
    }

    load();
    loadPreview();
})();
