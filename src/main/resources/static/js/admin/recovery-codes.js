(() => {
    const account = document.getElementById('account');
    const batch = document.getElementById('batch');
    const list = document.getElementById('codes');
    const error = document.getElementById('recovery-error');
    const issue = document.getElementById('issue');
    const revoke = document.getElementById('revoke');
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
    window.addEventListener('pagehide', clearCodes);
    window.addEventListener('pageshow', event => { if (event.persisted) location.reload(); });
    document.getElementById('print').addEventListener('click', () => window.print());
    document.getElementById('done').addEventListener('click', () => {
        clearCodes();
        location.reload();
    });

    async function change(discard) {
        if (issue.disabled) return;
        const prompt = discard
            ? '남은 코드를 모두 폐기할까요? 다시 발급하기 전까지는 이메일 인증만 사용할 수 있습니다.'
            : '복구 코드 10개를 발급할까요? 기존 코드는 즉시 폐기되며 새 코드는 한 번만 표시됩니다.';
        if (!window.confirm(prompt)) return;
        issue.disabled = true;
        if (revoke) revoke.disabled = true;
        error.textContent = '';
        try {
            const response = await fetch('/api/admin/recovery-codes', {
                method: discard ? 'DELETE' : 'POST', cache: 'no-store'
            });
            if (!response.ok) {
                const result = await response.json();
                error.textContent = result.message || '페이지를 새로고침하고 관리자 로그인을 확인해 주세요.';
                return;
            }
            if (discard) {
                location.reload();
                return;
            }
            const result = await response.json();
            for (const code of result.codes) {
                const item = document.createElement('li');
                item.textContent = code;
                list.appendChild(item);
            }
            account.hidden = true;
            batch.hidden = false;
            document.getElementById('save-title').focus();
        } catch {
            clearCodes();
            error.textContent = '처리 결과를 확인할 수 없습니다. 새로고침 후 발급 시각을 확인하세요. 저장하지 못한 코드는 새로 발급해야 합니다.';
        } finally {
            issue.disabled = false;
            if (revoke) revoke.disabled = false;
        }
    }
    issue.addEventListener('click', () => change(false));
    revoke?.addEventListener('click', () => change(true));
})();
