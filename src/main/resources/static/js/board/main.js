const container = document.querySelector('.board-home');
const posts = document.getElementById('feed-posts');

window.addEventListener('load', () => {
    initCommentModal();
    initFavoriteModal();
    bindBoardPager(container, {
        path: '/api/board/load',
        params: {limit: 10},
        render: renderPosts,
        onEnd() {
            if (!posts.childElementCount) {
                const empty = postElement('div', 'feed-empty');
                const write = postElement('a', 'btn btn-primary', '첫 글 쓰기');
                write.href = '/board/write';
                empty.append(postElement('h2', '', '아직 게시글이 없어요'), write);
                posts.append(empty);
                return;
            }
            posts.append(postElement('p', 'feed-end', '모든 게시물을 불러왔습니다'));
        },
    });
});

function renderPosts(data) {
    for (const board of data.boards) {
        const post = postElement('article', 'feed-post');
        const content = postElement('pre', '', board.content);
        post.append(createPostHeader(board, data.email));
        if (board.locked) {
            post.append(paidBoardPreview(board));
            posts.append(post);
            continue;
        }
        if (board.price > 0) {
            const state = board.member.email === data.email ? '판매 중' : '구매 완료';
            post.append(postElement('p', 'post-paid-label', state + ' · ' + board.price.toLocaleString('ko-KR') + '원'));
        }
        if (board.content) post.append(content);
        if (board.img.length) post.append(createPostGallery(board));
        post.append(createPostActions(board, data));
        if (board.member.acceptsSupport && board.member.email !== data.email) {
            const support = postElement('a', 'btn btn-sm btn-outline-primary mt-2', '작성자 후원하기');
            support.href = '/account/payments?support=' + board.member.id + '&board=' + board.id;
            post.append(support);
        }
        posts.append(post);
        if (board.content) initBoardContent(content);
        enableBoardImageSwipe(board.id, board.img);
    }
}

function createPostHeader(board, viewerEmail) {
    const member = board.member;
    const header = postElement('header', 'post-header');
    const profile = postElement('a', 'post-profile');
    profile.href = '/member/search/detail?email=' + encodeURIComponent(member.email);
    const image = postElement('img', 'profile-img');
    image.src = member.profile;
    image.alt = '';
    profile.append(image, postElement('strong', '', member.name));
    const date = new Date(board.registerTime);
    const detail = postElement('a', 'post-date', date.toLocaleDateString('ko-KR'));
    detail.href = '/board/view?id=' + board.id;
    detail.setAttribute('aria-label', detail.textContent + ' 게시글 상세 보기');
    header.append(profile, detail);
    if (member.email !== viewerEmail) {
        header.append(postButton('report-button', '신고', () => fnReportBoard(board.id)));
    }
    return header;
}

function createPostGallery(board) {
    const gallery = postElement('div', 'main-image-wrapper board-gallery');
    const image = postElement('img', 'board-gallery-image');
    image.id = 'main_img' + board.id;
    image.src = board.img[0].imgSrc;
    image.alt = board.member.name + '님의 게시글 사진';
    image.loading = 'lazy';
    image.addEventListener('dblclick', () => fnOnlyLike(board.id));

    const index = document.createElement('input');
    index.type = 'hidden';
    index.id = 'img' + board.id;
    index.value = 0;
    gallery.append(image, index);

    if (board.img.length > 1) {
        const previous = galleryArrow('left' + board.id, '‹', () => fnLeft(board.id, board.img));
        previous.classList.add('is-invisible');
        const next = galleryArrow('right' + board.id, '›', () => fnRight(board.id, board.img));
        const counter = postElement('span', 'image-counter', `1 / ${board.img.length}`);
        counter.id = 'imageCounter' + board.id;
        gallery.prepend(previous);
        gallery.append(next, counter);
    }

    preloadAdjacentImages(board.img, 0);
    return gallery;
}

function galleryArrow(id, text, onClick) {
    const button = postElement('button', 'arrow', text);
    button.type = 'button';
    button.id = id;
    button.setAttribute('aria-label', id.startsWith('left') ? '이전 사진' : '다음 사진');
    button.onclick = onClick;
    return button;
}

function postButton(className, label, action) {
    const button = postElement('button', className, label);
    button.type = 'button';
    button.onclick = action;
    return button;
}

function createPostActions(board, data) {
    const id = board.id;
    const actions = postElement('div', 'post-actions');
    const like = postButton('post-like', '', () => fnLike(id));
    const heart = postElement('img', 'icon');
    heart.id = 'like' + id;
    heart.src = data.like[id] ? '/img/ic_favorite.png' : '/img/ic_favorite_border.png';
    heart.alt = '';
    like.setAttribute('aria-label', '좋아요');
    like.setAttribute('aria-pressed', String(Boolean(data.like[id])));
    like.append(heart);
    const likes = postButton('post-count', '', () => fnHref(id));
    likes.title = '좋아요를 누른 사람';
    likes.append(postElement('span', 'post-label', '좋아요 '), postCount('like_cnt' + id, data.like_count[id]));

    const comments = postButton('post-comments', '', () => fnComment(id));
    const bubble = postElement('img', 'icon');
    bubble.id = 'comment' + id;
    bubble.src = '/img/ic_chat_black.png';
    bubble.alt = '';
    comments.append(bubble, postElement('span', 'post-label', '댓글 '), postCount('comment_cnt' + id, data.comment_count[id]));
    actions.append(like, likes, comments);
    if (window.studyReactions && data.email) {
        const other = board.member.email !== data.email && board.member.id;
        actions.append(postButton('post-reaction', '반응', () => window.studyReactions('board', id, other)));
    }

    const tools = postElement('div', 'post-tools');
    const task = postElement('a', 'board-task-icon');
    task.href = '/todo?boardId=' + id;
    task.setAttribute('aria-label', '할 일로 저장');
    task.title = '할 일로 저장';
    const share = postElement('button', 'board-share-icon');
    share.type = 'button';
    share.dataset.boardShare = id;
    share.setAttribute('aria-haspopup', 'dialog');
    share.setAttribute('aria-label', '채팅으로 공유');
    share.title = '채팅으로 공유';
    tools.append(task, share);
    if (window.BoardBookmarks) tools.append(window.BoardBookmarks.button(id, data.bookmarkedIds?.includes(id) === true));
    actions.append(tools);
    return actions;
}

function postCount(id, count) {
    const total = postElement('span', '', count);
    total.id = id;
    return total;
}

function postElement(tag, className, text = '') {
    const element = document.createElement(tag);
    element.className = className;
    element.textContent = text;
    return element;
}
