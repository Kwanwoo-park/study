import {bindAction, recoveryInfo} from './account-actions.mjs';

const missing = '존재하지 않는 회원정보입니다.';
bindAction(document.getElementById('find'), async () => {
    const info = recoveryInfo();
    if (!info) return;
    const data = await StudyClient.getJson('/api/member/find/info?' + new URLSearchParams(info));
    if (data.result > 0) {
        window.location.href = '/member/findByEmail?email=' + encodeURIComponent(data.member.email);
    } else {
        alert(missing);
    }
}, missing);
