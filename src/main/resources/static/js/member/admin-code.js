(() => {
    const form = document.getElementById('admin-code');
    const button = form.querySelector('button[type=submit]');
    const email = document.getElementById('digits');
    const backup = document.getElementById('backup-code');
    const toggle = document.getElementById('switch-method');
    const error = document.getElementById('code-error');
    let input = email || backup;

    toggle?.addEventListener('click', () => {
        const recover = input === email;
        input.value = '';
        error.textContent = '';
        email.disabled = document.getElementById('email-method').hidden = recover;
        backup.disabled = document.getElementById('recovery-method').hidden = !recover;
        input = recover ? backup : email;
        button.textContent = recover ? '복구하고 로그인' : '인증하고 로그인';
        toggle.textContent = recover ? '이메일 인증번호 사용' : '이메일을 받을 수 없나요? 복구 코드 사용';
        input.focus();
    });
    window.addEventListener('pagehide', () => { input.value = ''; });

    form.addEventListener('submit', async event => {
        event.preventDefault();
        if (button.disabled) return;
        if (input === backup && !/^[0-9a-f]{32}$/i.test(input.value.replace(/[- ]/g, ''))) {
            error.textContent = '복구 코드 32자를 모두 입력해 주세요.';
            return;
        }
        button.disabled = true;
        if (toggle) toggle.disabled = true;
        error.textContent = '';
        try {
            const response = await fetch('/api/member/admin-login', {
                method: 'POST', headers: {'Content-Type': 'application/json'},
                body: JSON.stringify({code: input.value})
            });
            const result = await response.json();
            if (response.ok && result.result === 1) {
                location.assign(result.recovered ? '/admin/recovery-codes#recovered' : '/admin/administrator');
                return;
            }
            error.textContent = result.message || '코드를 확인하거나 다시 로그인해 주세요.';
        } catch {
            error.textContent = '인증을 완료하지 못했습니다. 다시 시도해 주세요.';
        } finally {
            input.value = '';
            button.disabled = false;
            if (toggle) toggle.disabled = false;
        }
    });
})();
