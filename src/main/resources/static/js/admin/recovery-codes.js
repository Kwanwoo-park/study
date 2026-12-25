(() => {
    const account = document.getElementById('account');
    const batch = document.getElementById('batch');
    const list = document.getElementById('codes');
    const error = document.getElementById('recovery-error');
    const issue = document.getElementById('issue');
    const revoke = document.getElementById('revoke');
    const panel = document.getElementById('authenticator');
    const relogin = document.getElementById('relogin');
    const setup = document.getElementById('setup-app');
    const disable = document.getElementById('disable-app');
    const form = document.getElementById('confirm-app');
    const manual = document.getElementById('manual-key');
    const code = document.getElementById('app-code');
    let expiry;
    let pending = false;
    let leaving = false;

    function clearSetup() {
        clearTimeout(expiry);
        if (manual) manual.textContent = '';
        if (code) code.value = '';
        if (form) form.hidden = true;
        if (setup) setup.hidden = false;
    }

    function setBusy(value) {
        pending = value;
        for (const control of document.querySelectorAll('#account button, #authenticator button, #sign-out')) {
            control.disabled = value;
        }
    }

    function report(result) {
        if (result.code === 'ADMIN_RELOGIN_REQUIRED') {
            clearSetup();
            relogin.hidden = false;
            relogin.scrollIntoView({block: 'nearest'});
        }
        error.textContent = result.message || '페이지를 새로고침하고 관리자 로그인을 확인해 주세요.';
    }

    async function updateAuth(path, method, body) {
        if (pending) return;
        setBusy(true);
        error.textContent = '';
        try {
            const options = {method, cache: 'no-store'};
            if (body) {
                options.headers = {'Content-Type': 'application/json'};
                options.body = JSON.stringify(body);
            }
            const response = await fetch(path, options);
            if (leaving) return;
            if (!response.ok) {
                report(await response.json());
                return;
            }
            if (path.endsWith('/setup')) {
                const result = await response.json();
                if (leaving) return;
                manual.textContent = result.manualKey;
                setup.hidden = true;
                form.hidden = false;
                code.focus();
                expiry = setTimeout(() => {
                    clearSetup();
                    error.textContent = '등록 시간이 지났습니다. 새 설정 키로 다시 시작하세요.';
                }, 300000);
                return;
            }
            clearSetup();
            location.replace('/member/login');
        } catch {
            error.textContent = '결과를 확인할 수 없습니다. 다시 로그인해 설정 상태를 확인하세요.';
        } finally {
            if (code) code.value = '';
            setBusy(false);
        }
    }

    document.getElementById('sign-out').addEventListener('click', () => updateAuth('/api/member/logout', 'POST'));
    setup?.addEventListener('click', () => updateAuth('/api/admin/authenticator/setup', 'POST'));
    document.getElementById('cancel-app')?.addEventListener('click', clearSetup);
    form?.addEventListener('submit', event => {
        event.preventDefault();
        updateAuth('/api/admin/authenticator', 'POST', {code: code.value});
    });
    disable?.addEventListener('click', () => {
        if (window.confirm('인증 앱을 해제하고 모든 기기에서 로그아웃할까요? 다음 로그인부터 이메일 인증이 필요합니다.')) {
            updateAuth('/api/admin/authenticator', 'DELETE');
        }
    });

    if (location.hash === '#recovered') {
        document.getElementById('recovered').hidden = false;
        history.replaceState(null, '', location.pathname);
    }
    for (const time of account.querySelectorAll('time[datetime]')) {
        time.textContent = new Date(time.dateTime).toLocaleString('ko-KR');
    }

    function clearCodes() {
        list.replaceChildren();
        batch.hidden = true;
    }
    window.addEventListener('pagehide', () => { leaving = true; clearCodes(); clearSetup(); });
    window.addEventListener('pageshow', event => { if (event.persisted) location.reload(); });
    document.getElementById('print').addEventListener('click', () => window.print());
    document.getElementById('done').addEventListener('click', () => {
        clearCodes();
        location.reload();
    });

    async function change(discard) {
        if (pending) return;
        const prompt = discard
            ? '남은 코드를 모두 폐기할까요? 인증 수단을 잃어버리면 로그인하지 못할 수 있습니다.'
            : '복구 코드 10개를 발급할까요? 기존 코드는 즉시 폐기되며 새 코드는 한 번만 표시됩니다.';
        if (!window.confirm(prompt)) return;
        clearSetup();
        setBusy(true);
        error.textContent = '';
        try {
            const response = await fetch('/api/admin/recovery-codes', {
                method: discard ? 'DELETE' : 'POST', cache: 'no-store'
            });
            if (!response.ok) {
                const result = await response.json();
                report(result);
                return;
            }
            if (discard) {
                location.reload();
                return;
            }
            const result = await response.json();
            if (leaving) return;
            for (const code of result.codes) {
                const item = document.createElement('li');
                item.textContent = code;
                list.appendChild(item);
            }
            panel.hidden = true;
            account.hidden = true;
            batch.hidden = false;
            document.getElementById('save-title').focus();
        } catch {
            clearCodes();
            error.textContent = '처리 결과를 확인할 수 없습니다. 새로고침 후 발급 시각을 확인하세요. 저장하지 못한 코드는 새로 발급해야 합니다.';
        } finally {
            setBusy(false);
        }
    }
    issue.addEventListener('click', () => change(false));
    revoke?.addEventListener('click', () => change(true));
})();
