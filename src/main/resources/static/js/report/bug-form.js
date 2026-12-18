(() => {
    const form = document.getElementById('bugReportForm');
    const fields = form.querySelector('fieldset');
    const submit = form.querySelector('button[type="submit"]');
    const count = document.getElementById('bugCount');
    const error = document.getElementById('bugError');
    const success = document.getElementById('bugSuccess');
    const {title, screen, description} = form.elements;

    let traceId;
    try {
        const last=JSON.parse(sessionStorage.getItem('study.lastFailure'));
        if(last && Date.now()-last.at<86400000 && /^[0-9a-f-]{36}$/i.test(last.id)) {
            traceId=last.id;document.getElementById('traceChoice').hidden=false;
        }
    } catch { /* Storage can be disabled. */ }

    function updateCount() {
        count.textContent = description.value.length.toLocaleString('ko-KR') + ' / 2,000';
    }

    description.addEventListener('input', updateCount);
    updateCount();

    form.addEventListener('submit', async event => {
        event.preventDefault();
        if (fields.disabled || form.hidden) return;

        error.textContent = '';
        for (const field of [title, description]) {
            if (!field.value.trim()) {
                error.textContent = field === title ? '제목을 입력해 주세요.' : '상세 내용을 입력해 주세요.';
                field.focus();
                return;
            }
        }

        const report = {
            title: title.value.trim(),
            screen: screen.value.trim() || null,
            description: description.value.trim()
        };
        if(traceId && form.elements.attachTrace?.checked) report.traceId=traceId;
        fields.disabled = true;
        submit.textContent = '보내는 중…';
        try {
            const response = await fetch(form.action, {
                method: 'POST',
                headers: {'Content-Type': 'application/json'},
                body: JSON.stringify(report)
            });
            if (response.status !== 204) {
                if (response.status === 401 || response.redirected) {
                    error.textContent = '로그인 후 다시 신고해 주세요.';
                } else if (response.status === 429) {
                    error.textContent = '요청이 많습니다. 잠시 후 다시 시도해 주세요.';
                } else {
                    const data = response.status === 400 ? await response.json() : null;
                    error.textContent = data?.message || '신고를 접수하지 못했습니다. 잠시 후 다시 시도해 주세요.';
                }
                return;
            }
            form.reset();
            updateCount();
            form.hidden = true;
            success.hidden = false;
            success.focus();
        } catch {
            error.textContent = '신고 접수를 확인할 수 없습니다. 연결 상태를 확인해 주세요.';
        } finally {
            fields.disabled = false;
            submit.textContent = '신고 보내기';
        }
    });

    document.getElementById('newReport').addEventListener('click', () => {
        success.hidden = true;
        form.hidden = false;
        title.focus();
    });
})();
