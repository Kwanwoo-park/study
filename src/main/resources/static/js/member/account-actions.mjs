const retryMessage = '다시 시도하여주십시오';

export function bindAction(button, action, fallback) {
    button.addEventListener('click', async event => {
        event.preventDefault();
        if (button.disabled) return;
        button.disabled = true;
        try {
            await action();
        } catch (error) {
            alert(fallback || error.data?.message || retryMessage);
        } finally {
            button.disabled = false;
        }
    });
}

export function recoveryInfo() {
    const phone = document.getElementById('phone').value;
    const birth = document.getElementById('birth').value;
    if (phone.trim() && birth) return {birth, phone};
}

export function bindWithdrawal(button, target) {
    const self = target === undefined;
    const url = self ? '/api/member/withdrawal'
        : '/api/admin/member/withdrawal?' + new URLSearchParams({email: target.email});
    bindAction(button, async () => {
        const data = await StudyClient.json(url, {
            method: 'DELETE', credentials: 'include',
            headers: {'Content-Type': 'application/json; charset=utf-8'}
        });
        if (!self && !(data?.result >= 0)) {
            alert(data?.message || retryMessage);
            return;
        }
        alert('삭제되었습니다');
        if (self) window.location.href = '/member/login';
    });
}
