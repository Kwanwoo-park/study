import {bindSubmit} from '../core/forms.mjs';

const form = document.getElementById('registerForm');
const status = document.getElementById('registrationStatus');

bindSubmit(form, {
    button: document.getElementById('submit'),
    read: () => Object.fromEntries(new FormData(form)),
    async send(jsonBody) {
        status.textContent = '';
        try {
            await StudyClient.json('/api/member/register', {
                method: 'POST', credentials: 'include', headers: {'Content-Type': 'application/json'}, jsonBody
            }, {fallback: '회원가입을 처리하지 못했어요. 다시 시도해 주세요.'});
            alert('회원가입이 완료되었습니다.');
            window.location.href = '/member/login';
        } catch (error) {
            status.textContent = error.message;
        }
    }
});
