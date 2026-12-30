import {bindDiscussion} from './discussion.mjs';
import {initBoardContent} from './content.mjs';
import {bindBoardPager} from './pager.mjs';
import {feedCard} from './card.mjs';

const posts = document.getElementById('feed-posts');
bindDiscussion();
bindBoardPager(document.querySelector('.board-home'), {
    list: posts,
    path: '/api/board/load',
    params: {limit: 10},
    render(page) {
        for (const board of page.boards) {
            const post = feedCard(page, board);
            posts.append(post);
            initBoardContent(post.querySelector('pre'));
        }
    },
    onEnd() {
        posts.append(posts.childElementCount
            ? StudyUI.el('p', {class: 'feed-end'}, '모든 게시물을 불러왔습니다')
            : StudyUI.clone('feed-empty-template'));
    },
});
