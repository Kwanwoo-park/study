export async function toggleMemberFollow(button, env = window) {
    if (button.disabled) return;
    const following = button.dataset.following === 'true';
    button.disabled = true;
    try {
        const data = await env.StudyClient.json('/api/follow', {
            method: following ? 'DELETE' : 'POST',
            jsonBody: {email: button.dataset.email},
            credentials: 'include',
        });
        if (!(data.result > 0)) throw new Error('팔로우 변경 실패');
        button.dataset.following = String(!following);
        button.textContent = following ? '팔로우' : '팔로우 취소';
        return true;
    } catch (error) {
        console.error(error);
        env.alert('다시 시도하여주십시오');
        return false;
    } finally {
        button.disabled = false;
    }
}
