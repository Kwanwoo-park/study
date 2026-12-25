(() => {
    const form = document.getElementById('admin-code');
    const button = form.querySelector('button');
    const input = document.getElementById('digits');
    const error = document.getElementById('code-error');
    form.addEventListener('submit', async event => {
        event.preventDefault();
        if (button.disabled) return;
        button.disabled = true;
        error.textContent = '';
        try {
            const response = await fetch('/api/member/admin-login', {
                method: 'POST', headers: {'Content-Type': 'application/json'},
                body: JSON.stringify({code: input.value})
            });
            const result = await response.json();
            if (response.ok && result.result === 1) {
                location.assign('/admin/administrator');
                return;
            }
            error.textContent = result.message || '인증번호를 확인하거나 다시 로그인해 주세요.';
        } catch {
            error.textContent = '인증을 완료하지 못했습니다. 다시 시도해 주세요.';
        } finally {
            input.value = '';
            button.disabled = false;
        }
    });
})();
