(function () {
    const verification = window.MemberVerification;
    const button = document.getElementById('find');
    const email = document.getElementById('email');
    const sendButton = document.getElementById('email_certification');
    const check = document.getElementById('check');
    const code = document.getElementById('memailconfirm');
    const message = document.getElementById('memailconfirmTxt');
    email.value = new URLSearchParams(location.search).get('email') || email.value;

    sendButton.addEventListener('click', async () => {
        if (sendButton.disabled) return;
        const address = email.value.trim();
        if (!address) return alert('이메일을 입력해 주세요.');
        try {
            await verification.sendRecovery(sendButton, address);
            email.value = address;
            email.disabled = true;
            code.value = '';
            check.classList.remove('is-hidden');
            button.classList.remove('is-hidden');
            message.textContent = '이메일로 받은 인증번호를 5분 이내에 입력해 주세요.';
        } catch (error) {
            alert(error.message);
        }
    });

    button.addEventListener('click', async () => {
        if (button.disabled) return;
        const address = email.value.trim();
        if (!code.value.trim()) return alert('인증번호를 입력해 주세요.');
        button.disabled = true;
        try {
            await verification.verifyRecovery(address, code.value.trim());
            window.location.href = '/member/updatePassword/' + encodeURIComponent(address);
        } catch (error) {
            message.textContent = error.message;
        } finally {
            button.disabled = false;
        }
    });
})();
