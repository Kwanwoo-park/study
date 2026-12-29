(function () {
    const page = document.getElementById('passwordUpdatePage');
    const password = document.getElementById('password');
    const email = document.getElementById('email');
    const updateButton = document.getElementById('update');

    const verificationRequired = page.dataset.verificationRequired === 'true';
    let recovery;
    if (!verificationRequired) {
        try {
            recovery = JSON.parse(sessionStorage.getItem('passwordRecoveryVerification'));
        } catch (_) { /* Invalid or unavailable storage requires verification again. */ }
        if (!recovery || recovery.email !== email.value || recovery.expiresAt <= Date.now() || !recovery.token) {
            alert('이메일 인증을 먼저 완료해 주세요.');
            window.location.href = '/member/findByEmail';
            return;
        }
    }
    const sendButton = document.getElementById('sendVerification');
    const verifyButton = document.getElementById('verifyCode');
    const codeGroup = document.getElementById('verificationCodeGroup');
    const codeInput = document.getElementById('verificationCode');
    const verificationMessage = document.getElementById('verificationMessage');
    let emailVerified = !verificationRequired;

    sendButton?.addEventListener('click', sendVerificationCode);
    verifyButton?.addEventListener('click', verifyCode);
    codeInput?.addEventListener('input', () => {
        codeInput.value = codeInput.value.replace(/\D/g, '').slice(0, 6);
    });
    updateButton.addEventListener('click', updatePassword);
    password.addEventListener('keydown', event => {
        if (event.key === 'Enter') updateButton.click();
    });

    async function sendVerificationCode() {
        if (sendButton.disabled) return;
        sendButton.disabled = true;
        let delay = 0;
        showCodeMessage('인증번호를 발송하는 중입니다.', '');
        try {
            const response = await fetch('/api/member/password-verification/send', {
                method: 'POST',
                credentials: 'include'
            });
            if (response.status === 429) delay = response.headers.get('Retry-After');
            const data = await response.json();
            if (!response.ok || data.result < 0) {
                showCodeMessage(data.message || '인증번호를 발송하지 못했습니다.', 'error');
                return;
            }

            delay = data.resendAfterSeconds ?? 60;
            emailVerified = false;
            updateButton.disabled = true;
            codeGroup.classList.remove('is-hidden');
            codeInput.value = '';
            codeInput.disabled = false;
            verifyButton.disabled = false;
            showCodeMessage(data.message || '인증번호를 이메일로 발송했습니다.', 'success');
            codeInput.focus();
        } catch (error) {
            console.error(error);
            showCodeMessage('인증번호 발송 중 오류가 발생했습니다.', 'error');
        } finally {
            window.verificationResend(sendButton, delay);
        }
    }

    async function verifyCode() {
        const code = codeInput.value.trim();
        if (!/^\d{6}$/.test(code)) {
            showCodeMessage('인증번호 6자리를 입력해주세요.', 'error');
            return;
        }

        verifyButton.disabled = true;
        try {
            const response = await fetch('/api/member/password-verification/verify', {
                method: 'POST',
                headers: { 'Content-Type': 'application/json; charset=utf-8' },
                credentials: 'include',
                body: JSON.stringify({ code })
            });
            const data = await response.json();
            if (!response.ok || data.result < 0) {
                showCodeMessage(data.message || '인증번호를 확인해주세요.', 'error');
                return;
            }

            emailVerified = true;
            updateButton.disabled = false;
            codeInput.disabled = true;
            showCodeMessage(data.message || '이메일 인증이 완료되었습니다.', 'success');
        } catch (error) {
            console.error(error);
            showCodeMessage('이메일 인증 중 오류가 발생했습니다.', 'error');
        } finally {
            if (!emailVerified) verifyButton.disabled = false;
        }
    }

    async function updatePassword(event) {
        event?.preventDefault();
        if (verificationRequired && !emailVerified) {
            showCodeMessage('이메일 인증 후 비밀번호를 변경할 수 있습니다.', 'error');
            return;
        }
        if (!password.value) {
            alert('새 비밀번호를 입력해주세요.');
            return;
        }

        updateButton.disabled = true;
        try {
            const endpoint = verificationRequired
                ? '/api/member/updatePassword/authenticated'
                : '/api/member/updatePassword';
            const response = await fetch(endpoint, {
                method: 'PATCH',
                headers: { 'Content-Type': 'application/json; charset=utf-8' },
                credentials: 'include',
                body: JSON.stringify({
                    email: email.value,
                    password: password.value,
                    verificationToken: recovery?.token
                })
            });
            const data = await response.json();
            if (!response.ok || data.result < 0) {
                if (!verificationRequired && response.status === 403) {
                    sessionStorage.removeItem('passwordRecoveryVerification');
                    alert(data.message || '인증 시간이 만료되었습니다. 다시 인증해 주세요.');
                    window.location.href = '/member/findByEmail';
                    return;
                }
                if (verificationRequired) {
                    emailVerified = false;
                    codeInput.value = '';
                    codeInput.disabled = false;
                    verifyButton.disabled = false;
                    showCodeMessage('인증번호를 다시 발급받아 인증해주세요.', 'error');
                }
                alert(data.message || '비밀번호를 변경하지 못했습니다.');
                return;
            }

            alert('비밀번호가 정상적으로 변경되었습니다. 다시 로그인해주세요.');
            if (!verificationRequired) sessionStorage.removeItem('passwordRecoveryVerification');
            window.location.href = '/member/login';
        } catch (error) {
            console.error(error);
            alert('비밀번호 변경 중 오류가 발생했습니다.');
        } finally {
            updateButton.disabled = verificationRequired && !emailVerified;
        }
    }

    function showCodeMessage(text, type) {
        if (!verificationMessage) return;
        verificationMessage.textContent = text;
        verificationMessage.classList.remove('success', 'error');
        if (type) verificationMessage.classList.add(type);
    }
})();
