import {createCursorList} from '../core/cursor-list.mjs';
import {toggleMemberFollow} from '../follow/actions.mjs';

// Both standalone pages and modals page through the same three member lists.
export function bindMemberList(container, {type, modal = false}, env = window) {
    const {document, StudyClient, StudyUI} = env;
    const favorites = type === 'favorite';
    const endpoint = favorites ? '/api/favorite/list?id=' : '/api/follow/' + type + '?email=';
    const emptyMessage = {
        favorite: '아직 반응한 회원이 없습니다',
        follower: '팔로워가 없습니다',
        following: '팔로잉 중인 회원이 없습니다'
    }[type];
    const pages = createCursorList({
        list: container, label: favorites ? '반응한 회원' : '회원',
        read({target, nextCursor}, signal) {
            const url = endpoint + encodeURIComponent(target) + '&cursor=' + (nextCursor - 1) + '&limit=10';
            return StudyClient.getJson(url, {signal});
        },
        render: (data, page) => appendPage(page, data),
    }, env);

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

        const rows = items.map((item, index) => memberRow({
            profile: favorites ? item.member : item[type],
            emoji: favorites ? item.emoji : null,
            number: offset + index + 1,
            viewer: data.email,
            following: Boolean(followed?.[item.id])
        }));

        if (!current.list) {
            current.list = document.createElement('ul');
            current.list.className = type + '-modal-list';
            container.append(current.list);
        }
        current.list.append(...rows);
    }

    function memberRow({profile, emoji, number, viewer, following}) {
        const row = StudyUI.clone('member-list-row');
        row.className = modal ? type + '-modal-item' : 'list-group-item';
        const index = row.querySelector('[data-member-index]');
        if (modal) index.remove();
        else index.textContent = String(number);

        const name = row.querySelector('[data-member-name]');
        name.href = '/member/search/detail?email=' + encodeURIComponent(profile.email);
        name.textContent = (emoji ? emoji + ' ' : '') + (profile.name ?? '');
        row.querySelector('[data-member-avatar]').src = profile.profile ?? '';
        row.querySelector('[data-member-email]').textContent = profile.email;

        const button = row.querySelector('[data-action]');
        if (profile.email === viewer) button.remove();
        else {
            button.dataset.following = String(following);
            button.dataset.email = profile.email;
            button.textContent = following ? '팔로우 취소' : '팔로우';
        }
        return row;
    }

    container.addEventListener('click', event => {
        const button = event.target.closest('[data-action="follow"]');
        if (button) toggleMemberFollow(button, env);
    });
    return {open: target => pages.open({target, list: modal ? null : container}), close: pages.close};
}

export function startMemberList(env) {
    const list = env.document.querySelector('[data-member-list]');
    const {mode, targetEmail, boardId} = list.closest('main').dataset;
    return bindMemberList(list, {type: mode ?? 'favorite'}, env).open(targetEmail ?? boardId);
}
