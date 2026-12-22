// Both standalone pages and modals page through the same three member lists.
function bindMemberList(container, {type, modal = false, rowClass, rowHtml}) {
    const favorites = type === 'favorite';
    const endpoint = favorites ? '/api/favorite/list?id=' : '/api/follow/' + type + '?email=';
    const emptyMessage = {
        favorite: '아직 반응한 회원이 없습니다',
        follower: '팔로워가 없습니다',
        following: '팔로잉 중인 회원이 없습니다'
    }[type];
    let view;

    function close() {
        view?.controller.abort();
        view = null;
        container.replaceChildren();
    }

    function open(target) {
        close();
        view = {
            url: endpoint + encodeURIComponent(target),
            controller: new AbortController(),
            nextCursor: 1,
            loading: false,
            list: modal ? null : container
        };
        return load();
    }

    async function load() {
        const current = view;
        if (!current?.nextCursor || current.loading) return;
        current.loading = true;
        try {
            const url = current.url + '&cursor=' + (current.nextCursor - 1) + '&limit=10';
            const response = await fetch(url, {credentials: 'include', signal: current.controller.signal});
            const data = await response.json();
            if (view !== current) return;
            if (!response.ok || data.result < 0) throw new Error('회원 목록 조회 실패');
            appendPage(current, data);
            current.nextCursor = data.nextCursor;
        } catch (error) {
            if (view !== current) return;
            console.error(error);
            alert('다시 시도하여주십시오');
        } finally {
            current.loading = false;
        }
    }

    function appendPage(current, data) {
        const items = favorites ? data.list : data[type];
        const followed = favorites ? data.following : data.follow;
        const offset = current.list?.children.length ?? 0;
        if (!items.length) {
            if (offset) return;
            const empty = document.createElement(modal ? 'div' : 'li');
            if (!modal) empty.className = 'list-group-item';
            empty.textContent = emptyMessage;
            container.append(empty);
            return;
        }

        const rows = items.map((item, index) => {
            const profile = favorites ? item.member : item[type];
            const email = escapeHtml(profile.email);
            const button = profile.email === data.email ? '' : `
                <button type="button" class="btn btn-outline-primary" data-action="follow"
                        data-following="${Boolean(followed[item.id])}" data-email="${email}">${followed[item.id] ? '팔로우 취소' : '팔로우'}</button>`;
            const row = document.createElement('li');
            row.className = rowClass;
            row.innerHTML = rowHtml({
                number: offset + index + 1, button, email,
                name: (favorites && item.emoji ? escapeHtml(item.emoji) + ' ' : '') + escapeHtml(profile.name), image: escapeHtml(profile.profile),
                href: '/member/search/detail?email=' + encodeURIComponent(profile.email)
            });
            return row;
        });

        if (!current.list) {
            current.list = document.createElement('ul');
            current.list.className = type + '-modal-list';
            container.append(current.list);
        }
        current.list.append(...rows);
    }

    container.addEventListener('scroll', () => {
        if (container.scrollTop + container.clientHeight >= container.scrollHeight - 10) load();
    });
    container.addEventListener('click', event => {
        const button = event.target.closest('[data-action="follow"]');
        if (button) toggleMemberFollow(button);
    });
    return {open, close, get opened() { return Boolean(view); }};
}
