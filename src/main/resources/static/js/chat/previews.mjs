// One page can contain several links to the same post or video. Fan each response out to all of them.
function batch(load, key, {cacheSize = 0, delay = 0, limit = 100} = {}) {
    const pending = new Map();
    const cache = new Map();
    let scheduled = false;

    async function flush() {
        const entries = [...pending].slice(0, limit);
        const ids = entries.map(([id]) => id);
        for (const id of ids) pending.delete(id);
        try {
            const values = new Map((await load(ids)).map(item => [String(key(item)), item]));
            for (const [id, renderers] of entries) {
                const value = values.get(id);
                if (cacheSize && value) {
                    cache.set(id, value);
                    if (cache.size > cacheSize) cache.delete(cache.keys().next().value);
                }
                for (const render of renderers) render(value);
            }
        } catch {
            // Preserve the original links when a preview request is interrupted.
        } finally {
            if (pending.size) setTimeout(flush, delay ? 150 : 0);
            else scheduled = false;
        }
    }

    return (id, render) => {
        id = String(id);
        if (cache.has(id)) return render(cache.get(id));
        if (!pending.has(id)) pending.set(id, []);
        pending.get(id).push(render);
        if (scheduled) return;
        scheduled = true;
        if (delay) setTimeout(flush, delay);
        else queueMicrotask(flush);
    };
}

export function createChatPreviews({StudyClient, StudyUI, IntersectionObserver}, roomId) {
    const {el} = StudyUI;
    // Board visibility can change at any time. Only the video catalog is cached.
    const post = batch(ids => StudyClient.getJson('/api/board/shared-previews?' +
        new URLSearchParams({ids: ids.join(',')}), {cache: 'no-store'}), item => item.boardId);
    const video = batch(ids => StudyClient.getJson('/api/studio/videos?ids=' + ids.join(',')),
        item => item.id, {cacheSize: 200, delay: 30});
    const webLinks = batch(async ids => {
        const path = '/api/chat/rooms/' + encodeURIComponent(roomId) + '/link-previews?ids=' + ids.map(encodeURIComponent).join(',');
        const data = await StudyClient.getJson(path, {cache: 'no-store', redirect: 'error', signal: AbortSignal.timeout?.(6000)});
        return data.result === 10 ? data.list : [];
    }, item => item.id, {limit: 8});
    const observer = IntersectionObserver && new IntersectionObserver(entries => {
        for (const {target, isIntersecting} of entries) {
            if (!isIntersecting && target.isConnected) continue;
            observer.unobserve(target);
            if (target.isConnected) loadWeb(target);
        }
    });

    function web(id, url) {
        let path = url.pathname.split('/').filter(Boolean).at(-1) || '웹페이지 열기';
        try { path = decodeURIComponent(path); } catch { /* Keep the original path when escapes are incomplete. */ }
        const link = el('a', {class: 'chat-web-card', href: url.href, rel: 'noreferrer', 'data-preview-id': id},
            el('strong', {}, path), el('small', {}, url.host));
        if (observer) observer.observe(link);
        else loadWeb(link);
        return link;
    }

    function loadWeb(link) {
        webLinks(link.dataset.previewId, data => {
            // Edits replace the whole card. A late response must also match the current destination.
            if (!data || !link.isConnected) return;
            let url;
            try { url = new URL(data.url); } catch { return; }
            if (url.href.split('#')[0] !== link.href.split('#')[0]) return;

            const title = link.firstElementChild;
            if (data.title) title.textContent = data.title;
            if (data.description) link.querySelector('small').before(el('span', {}, data.description));
            const image = data.image;
            if (typeof image === 'string' && image.length <= 350000 &&
                /^data:image\/(?:jpeg|png|gif|webp);base64,[a-z0-9+/]+={0,2}$/i.test(image)) {
                title.before(el('img', {src: image, alt: ''}));
            }
        });
    }

    function card(boardId) {
        const title = el('strong', {class: 'chat-message-text'}, '공유한 게시글');
        const action = el('small', {}, '원문 보기 ›');
        const link = el('a', {class: 'chat-board-card', href: '/board/view?' + new URLSearchParams({id: boardId})},
            title, action);
        post(boardId, data => {
            if (!data) {
                link.removeAttribute('href');
                title.textContent = '볼 수 없는 게시글';
                action.textContent = '삭제되었거나 열람 권한이 없습니다.';
                return;
            }
            title.textContent = data.author + '님의 게시글';
            if (data.content) action.before(el('span', {}, data.content));
            if (data.thumbnailUrl) link.prepend(el('img', {...StudyUI.mediaThumbnail(data.thumbnailUrl), loading: 'lazy'}));
        });
        return link;
    }

    function cover(id, link) {
        video(id, data => {
            if (!data?.cover) return;
            link.prepend(el('img', {src: data.cover, alt: '', loading: 'lazy', referrerpolicy: 'no-referrer',
                style: 'display:block;max-width:100%;width:220px;border-radius:10px'}));
        });
    }

    return {card, cover, web};
}
