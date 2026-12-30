import {bindAction, recoveryInfo} from './account-actions.mjs';

bindAction(document.getElementById('update'), async () => {
    const info = recoveryInfo();
    if (!info) return alert('입력 값들을 확인해주세요');
    const response = await StudyClient.request('/api/member/updatePhone', {
        method: 'PATCH', credentials: 'include',
        jsonBody: {email: document.getElementById('email').value, ...info}
    });
    const data = await response.json();
    if (Number(data.result) === -2) {
        alert('입력 값들을 확인해주세요');
    } else if (response.ok && data.result > 0) {
        alert('회원 정보 저장 완료되었습니다');
        window.location.href = '/board/main';
    } else {
        alert('다시 시도하여주십시오');
    }
});
