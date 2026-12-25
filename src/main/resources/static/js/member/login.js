const button = document.getElementById('login');
const email = document.getElementById('email');
const password = document.getElementById('password');
const appealLink = document.getElementById('appealLink');

const url = new URL(window.location.href);
const urlParams = url.searchParams;
const requestedUrl = urlParams.get('url');

function loginDestination() {
    if (!requestedUrl) return '/board/main';
    try {
        const target = new URL(requestedUrl, url.origin);
        if (target.origin === url.origin) return target.href;
    } catch (error) { /* An invalid destination falls back to the feed. */ }
    return '/board/main';
}

const updateAppealLink = () => {
    const enteredEmail = email.value.trim();
    appealLink.href = enteredEmail
        ? `/appeal?email=${encodeURIComponent(enteredEmail)}`
        : '/appeal';
};
email.addEventListener('input', updateAppealLink);
updateAppealLink();

const loginForm = document.getElementById('login-form');
const loginError = document.getElementById('login-error');

loginForm.addEventListener('submit', async event => {
    event.preventDefault();
    if (button.disabled) return;
    button.disabled = true;
    loginError.textContent = '';

    try {
        const response = await fetch('/api/member/login', {
            method: 'PATCH',
            headers: {'Content-Type': 'application/json'},
            credentials: 'include',
            body: JSON.stringify({email: email.value, password: password.value}),
        });
        const result = await response.json();
        if (response.status === 202 && result.verificationRequired) {
            password.value = '';
            location.assign('/member/login/verify');
            return;
        }
        if (response.ok && result.result > 0) {
            if (!requestedUrl) alert(result.member.name + '님 환영합니다!');
            window.location.href = loginDestination();
        } else {
            loginError.textContent = result.message || '이메일이나 비밀번호를 확인해 주세요.';
        }
    } catch (error) {
        console.error('로그인 요청 오류', error);
        loginError.textContent = '로그인 요청을 완료하지 못했어요. 다시 시도해 주세요.';
    } finally {
        button.disabled = false;
    }
});
