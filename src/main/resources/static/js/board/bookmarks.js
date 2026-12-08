(function () {
    function update(button, saved) {
        button.dataset.saved = String(saved);
        button.setAttribute('aria-pressed', String(saved));
        const action = saved ? '저장 취소' : '나만 저장';
        if (button.classList.contains('board-bookmark-icon')) button.title = action;
        else button.textContent = action;
    }

    function button(boardId, saved) {
        const element = document.createElement('button');
        element.type = 'button';
        element.className = 'board-bookmark-icon';
        element.setAttribute('aria-label', '나만 저장');
        element.dataset.boardBookmark = String(boardId);
        update(element, saved);
        return element;
    }

    document.addEventListener('click', async event => {
        const button = event.target.closest('button[data-board-bookmark]');
        if (!button || button.disabled) return;
        button.disabled = true;
        try {
            const id = encodeURIComponent(button.dataset.boardBookmark);
            const response = await fetch(`/api/board/bookmarks/${id}`, {
                method: button.dataset.saved === 'true' ? 'DELETE' : 'PUT',
                credentials: 'include'
            });
            const data = await response.json();
            if (!response.ok) throw new Error(data.message || '게시글 저장을 변경하지 못했습니다.');
            update(button, data.saved);
            if (button.hasAttribute('data-bookmark-list') && !data.saved) window.location.reload();
        } catch (error) {
            alert(error.message);
        } finally {
            button.disabled = false;
        }
    });

    window.BoardBookmarks = {button};
})();
