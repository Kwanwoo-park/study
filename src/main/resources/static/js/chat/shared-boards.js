(() => {
    const pending = new Map();

    function card(boardId) {
        const link = document.createElement('a');
        link.className = 'chat-board-card';
        link.href = '/board/view?' + new URLSearchParams({id: boardId});
        const title = document.createElement('strong');
        title.className = 'chat-message-text';
        title.textContent = '공유한 게시글';
        const action = document.createElement('small');
        action.textContent = '원문 보기 ›';
        link.append(title, action);

        if (!pending.size) queueMicrotask(loadPending);
        if (!pending.has(boardId)) pending.set(boardId, []);
        pending.get(boardId).push(link);
        return link;
    }

    function loadPending() {
        const entries = Array.from(pending);
        pending.clear();
        for (let start = 0; start < entries.length; start += 100) {
            loadPreviews(entries.slice(start, start + 100));
        }
    }

    async function loadPreviews(entries) {
        const ids = entries.map(([id]) => id);
        try {
            const response = await fetch('/api/board/shared-previews?' + new URLSearchParams({ids: ids.join(',')}), {
                cache: 'no-store'
            });
            if (!response.ok) return;
            const previews = new Map((await response.json()).map(post => [post.boardId, post]));
            for (const [id, links] of entries) {
                for (const link of links) update(link, previews.get(id));
            }
        } catch {
            // The original link still checks access if the preview request is interrupted.
        }
    }

    function update(link, post) {
        const title = link.querySelector('strong');
        const action = link.querySelector('small');
        if (!post) {
            link.removeAttribute('href');
            title.textContent = '볼 수 없는 게시글';
            action.textContent = '삭제되었거나 열람 권한이 없습니다.';
            return;
        }
        title.textContent = post.author + '님의 게시글';
        if (post.content) {
            const excerpt = document.createElement('span');
            excerpt.textContent = post.content;
            action.before(excerpt);
        }
        if (post.thumbnailUrl) {
            const image = document.createElement('img');
            image.alt = '';
            image.loading = 'lazy';
            image.src = post.thumbnailUrl;
            link.prepend(image);
        }
    }

    window.ChatSharedBoards = {card};
})();
