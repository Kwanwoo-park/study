(() => {
    const form = document.getElementById('admin-call-end');
    const result = document.getElementById('admin-call-result');
    const button = form.querySelector('button');
    form.addEventListener('submit', async event => {
        event.preventDefault();
        const id = form.elements.callId.value.trim();
        if (button.disabled || !/^[a-zA-Z0-9_-]{1,128}$/.test(id)) return;
        if (!confirm('통화 번호 ' + id + '의 모든 참여자 연결을 즉시 종료할까요?')) return;
        button.disabled = true;
        result.textContent = '통화를 종료하고 있습니다.';
        try {
            const response = await StudyClient.request('/api/admin/chat/audio-call/' + encodeURIComponent(id),
                {method: 'DELETE', redirect: 'error'});
            const body = await response.json().catch(() => ({}));
            if (!response.ok || body.result !== 1) {
                result.textContent = body.message || '통화 번호와 진행 상태를 확인해 주세요.';
                return;
            }
            result.textContent = '통화를 강제로 종료했습니다.';
            form.reset();
        } catch {
            result.textContent = '종료 결과를 확인할 수 없습니다. 연결 상태를 확인해 주세요.';
        } finally { button.disabled = false; }
    });
})();
