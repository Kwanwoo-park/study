(function () {
    function countdown(button, seconds) {
        const label = button.textContent;
        const until = Date.now() + Number(seconds) * 1000;
        function update() {
            const remaining = Math.ceil((until - Date.now()) / 1000);
            button.disabled = Number.isFinite(remaining) && remaining > 0;
            button.textContent = button.disabled ? `${label} (${remaining}초)` : label;
            if (button.disabled) setTimeout(update, 1000);
        }
        update();
    }

    const storageKey = 'passwordRecoveryVerification';
    const recoveryError = '이메일 인증에 실패했습니다. 다시 시도해 주세요.';

    async function post(url, jsonBody, accepted, fallback) {
        const response = await StudyClient.request(url, {method: 'POST', credentials: 'include', jsonBody});
        const data = await response.json().catch(() => null);
        if (!response.ok || !data || !accepted(data)) {
            const error = new Error(data?.message || fallback);
            if (response.status === 429) error.retryAfter = response.headers.get('Retry-After');
            throw error;
        }
        return data;
    }

    async function send(button, url, jsonBody, accepted, fallback) {
        button.disabled = true;
        let delay = 0;
        try {
            const data = await post(url, jsonBody, accepted, fallback);
            delay = data.resendAfterSeconds ?? 60;
            return data;
        } catch (error) {
            delay = error.retryAfter ?? 0;
            throw error;
        } finally {
            countdown(button, delay);
        }
    }

    function clearRecovery() {
        sessionStorage.removeItem(storageKey);
    }

    function recoveryToken(email) {
        try {
            const proof = JSON.parse(sessionStorage.getItem(storageKey));
            if (proof?.email === email && proof.expiresAt > Date.now()) return proof.token;
        } catch (_) { /* Invalid or unavailable storage requires verification again. */ }
    }

    async function sendRecovery(button, email) {
        await send(button, '/api/mail/confirm', {email}, data => data.status === 'ok', recoveryError);
        clearRecovery();
    }

    async function verifyRecovery(email, code) {
        const data = await post('/api/mail/verify', {email, code},
            data => data.status === 'ok' && data.verificationToken, recoveryError);
        sessionStorage.setItem(storageKey, JSON.stringify({
            email, token: data.verificationToken, expiresAt: Date.now() + 5 * 60 * 1000
        }));
    }

    const acceptedChange = data => data.result >= 0;
    function sendChange(button) {
        return send(button, '/api/member/password-verification/send', undefined,
            acceptedChange, '인증번호를 발송하지 못했습니다.');
    }

    function verifyChange(code) {
        return post('/api/member/password-verification/verify', {code},
            acceptedChange, '인증번호를 확인해주세요.');
    }

    window.MemberVerification = Object.freeze({
        sendRecovery, verifyRecovery, clearRecovery, recoveryToken, sendChange, verifyChange
    });

    const button = document.getElementById('registrationResend');
    if (button?.form) {
        let submitting = false;
        countdown(button, button.dataset.resendSeconds);
        button.form.addEventListener('submit', event => {
            if (button.disabled) event.preventDefault();
            else {
                submitting = true;
                button.disabled = true;
            }
        });
        window.addEventListener('pageshow', event => {
            if (event.persisted && submitting) {
                submitting = false;
                button.disabled = false;
            }
        });
    }
})();
