import {bindAction, bindWithdrawal} from '../member/account-actions.mjs';

const role = document.getElementById('role').innerText;
const change = document.getElementById('change');
if (role === 'USER' || role === 'DENIED') {
    const deny = role === 'USER';
    change.innerText = deny ? 'Access Deny' : 'Access Permit';
    bindAction(change, async () => {
        const data = await StudyClient.json('/api/admin/member/' + (deny ? 'deny' : 'permit'), {
            method: 'PATCH', credentials: 'include',
            jsonBody: {id: document.getElementById('mid').value}
        });
        if (data.result > 0) {
            alert(deny ? '접근이 거부 되었습니다.' : '접근이 허가 되었습니다.');
            window.location.reload();
        } else {
            alert(data.message || '다시 시도하여주십시오');
        }
    });
} else {
    change.style.display = 'none';
}

bindWithdrawal(document.getElementById('delete'), {email: document.getElementById('email').innerText});
