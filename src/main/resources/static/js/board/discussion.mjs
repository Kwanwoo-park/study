import {bindBookmarks} from './bookmarks.mjs';
import {historyModal} from '../core/history-modal.mjs';
import {createCommentPanel} from '../comment/panel.mjs';
import {bindMemberList} from '../member/list.mjs';

export function memberModal(type, env = window) {
    const list = bindMemberList(env.document.getElementById(type + 'ModalBody'), {type, modal: true}, env);
    const favorite = type === 'favorite';
    return historyModal({
        type, valueKey: favorite ? 'boardId' : 'memberEmail',
        url: favorite ? null : email => '/follow/' + type + '?email=' + encodeURIComponent(email),
        onOpen: list.open, onClose: list.close,
    }, env);
}

export function bindDiscussion(env = window) {
    const {document, location} = env;
    const byId = id => document.getElementById('commentModal' + id);
    const panel = createCommentPanel({
        list: byId('List'),
        scrollArea: byId('Body'),
        input: byId('Input'),
        submit: byId('Submit'),
        cancel: byId('Cancel'),
        onCount(boardId, count) {
            byId('Title').textContent = `댓글 ${count}개`;
            const counter = document.getElementById('comment_cnt' + boardId);
            if (counter) counter.textContent = count;
        },
    }, env);
    const comment = historyModal({
        type: 'comment', valueKey: 'boardId',
        onOpen(boardId) {
            byId('Title').textContent = '댓글';
            return panel.open(boardId, location.pathname + location.search + location.hash);
        },
        onClose: panel.close,
    }, env);
    const favorite = memberModal('favorite', env);
    document.addEventListener('click', event => {
        const button = event.target.closest('[data-likes], [data-comments]');
        if (!button) return;
        if (button.dataset.likes) favorite.open(Number(button.dataset.likes));
        else if (button.dataset.comments) comment.open(Number(button.dataset.comments));
    });
    bindBookmarks(env);
    return {comment, favorite};
}
