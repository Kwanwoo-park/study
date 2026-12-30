import {createCommentPanel} from './panel.mjs';

const commentPanel = createCommentPanel({
    list: document.getElementById('commentList'),
    input: document.getElementById('comments'),
    submit: document.getElementById('submit'),
    cancel: document.getElementById('cancel'),
    standalone: true,
});

const query = new URLSearchParams(location.search);
const positiveId = name => {
    const id = Number(query.get(name));
    return Number.isSafeInteger(id) && id > 0 ? id : null;
};
commentPanel.open(document.querySelector('.comment-list-page main').dataset.boardId, '', {
    comment: positiveId('commentId'), reply: positiveId('replyId'),
});
