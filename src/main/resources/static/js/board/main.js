const container = document.querySelector('.container');
const searchParams = new URLSearchParams(window.location.search);
const query = (searchParams.get('query') || '').trim();
const savedOnly = searchParams.get('savedOnly') === 'true';
const searching = Boolean(query || savedOnly);
const searchInput = document.getElementById('board-query');
const savedFilter = document.getElementById('board-saved-only');
if (searchInput) searchInput.value = query;
if (savedFilter) savedFilter.checked = savedOnly;

let nextCursor = 1;
let loading = false;

window.onload = function() {
    initCommentModal();
    initFavoriteModal();
    loadMorePosts();
}

container.addEventListener('scroll', () => {
    if (container.scrollTop + container.clientHeight >= container.scrollHeight - 1) {
        loadMorePosts();
    }
})

async function loadMorePosts() {
    if (loading || !nextCursor) return;
    loading = true;
    try {
        const params = new URLSearchParams({cursor: nextCursor - 1, limit: 10});
        if (searching) {
            params.set('query', query);
            params.set('savedOnly', savedOnly);
        }
        const endpoint = searching ? '/api/board/search' : '/api/board/load';
        const res = await fetch(`${endpoint}?${params}`, {
            credentials: "include",
        });
        const data = await res.json();

        if (data['result'] > 0) {
            renderPosts(data);

            nextCursor = data.nextCursor;

            if (!nextCursor){
                if (!document.getElementById('loading')) {
                    const load = document.createElement('span')
                    load.id = 'loading'
                    load.innerText = searching && data.boards.length === 0 ? '일치하는 게시글이 없습니다' : '모든 게시물을 불러왔습니다';
                    container.append(load);
                }
            }
        } else
            alert("다시 시도하여주십시오");
    } catch (e) {
        console.error('로드 오류', e);
    } finally {
        loading = false;
    }
}

function renderPosts(data) {
    for (const board of data.boards) {
        const post = postElement('div', 'main');
        const content = postElement('pre', '', board.content);
        post.append(createPostProfile(board.member));
        if (board.img.length) post.append(createPostGallery(board));
        post.append(createPostInfo(board, data, content));
        container.append(post);
        initBoardContent(content);
        enableBoardImageSwipe(board.id, board.img);
    }
}

function createPostProfile(member) {
    const profile = postElement('div', 'profile');
    const image = postElement('img', 'profile-img');
    image.src = member.profile;
    profile.onclick = () => fnProfile(member.email);
    profile.append(image, postElement('span', 'name', member.name));
    return profile;
}

function createPostGallery(board) {
    const gallery = postElement('div', 'main-image-wrapper board-gallery');
    const image = postElement('img', 'board-gallery-image');
    image.id = 'main_img' + board.id;
    image.src = board.img[0].imgSrc;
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
    button.onclick = onClick;
    return button;
}

function createPostInfo(board, data, content) {
    const id = board.id;
    const info = postElement('div', 'info');
    const date = new Date(board.registerTime);
    const registration = `${date.getFullYear()}년 ${date.getMonth() + 1}월 ${date.getDate()}일`;
    const author = postElement('a', 'name', board.member.name);
    author.href = `/member/search/detail?email=${encodeURIComponent(board.member.email)}`;

    info.append(
        createPostActions(board, data.email, data.like[id], data.bookmarkedIds?.includes(id) === true),
        createPostCount('like', '좋아요', 'like_cnt' + id, data.like_count[id], '개', () => fnHref(id)),
        author,
        content,
        createPostCount('comment', '댓글', 'comment_cnt' + id, data.comment_count[id], '개 모두 보기', () => fnComment(id)),
        postElement('label', 'date', registration)
    );
    return info;
}

function createPostActions(board, viewerEmail, liked, saved) {
    const actions = postElement('div', 'icon-box');
    const like = postElement('img', 'icon');
    like.id = 'like' + board.id;
    like.src = liked ? '/img/ic_favorite.png' : '/img/ic_favorite_border.png';
    like.onclick = () => fnLike(board.id);

    const comment = postElement('img', 'icon');
    comment.id = 'comment' + board.id;
    comment.src = '/img/ic_chat_black.png';
    comment.onclick = () => fnComment(board.id);
    actions.append(like, comment);
    if (window.BoardBookmarks) actions.append(window.BoardBookmarks.button(board.id, saved));
    const task = postElement('a', 'btn btn-outline-secondary btn-sm', '할 일로 저장');
    task.href = `/todo?boardId=${board.id}`;
    actions.append(task);

    if (board.member.email !== viewerEmail) {
        const report = postElement('button', 'btn btn-outline-danger btn-sm report-button', '신고');
        report.type = 'button';
        report.onclick = () => fnReportBoard(board.id);
        actions.append(report);
    }
    return actions;
}

function createPostCount(className, label, id, count, suffix, onClick) {
    const row = postElement('div', className);
    const total = postElement('label', 'form-label', count);
    total.id = id;
    row.onclick = onClick;
    row.append(postElement('label', 'form-label', label), total, postElement('label', 'form-label', suffix));
    return row;
}

function postElement(tag, className, text = '') {
    const element = document.createElement(tag);
    element.className = className;
    element.textContent = text;
    return element;
}
