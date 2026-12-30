export function updateBookmark(button, saved) {
    button.dataset.saved = String(saved);
    button.setAttribute('aria-pressed', String(saved));
    const action = saved ? '저장 취소' : '나만 저장';
    if (button.classList.contains('board-bookmark-icon')) button.title = action;
    else button.textContent = action;
}

export function bindBookmarks(env = window) {
    env.document.addEventListener('click', change);

    async function change(event) {
        const button = event.target.closest('button[data-board-bookmark]');
        if (!button || button.disabled) return;
        button.disabled = true;
        try {
            const id = encodeURIComponent(button.dataset.boardBookmark);
            const data = await env.StudyClient.json(`/api/board/bookmarks/${id}`, {
                method: button.dataset.saved === 'true' ? 'DELETE' : 'PUT',
                credentials: 'include'
            }, {fallback: '게시글 저장을 변경하지 못했습니다.'});
            updateBookmark(button, data.saved);
        } catch (error) {
            env.alert(error.message);
        } finally {
            button.disabled = false;
        }
    }
}
