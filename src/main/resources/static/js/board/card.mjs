import {bindBoardGallery, boardReactionControl} from './common-actions.mjs';
import {updateBookmark} from './bookmarks.mjs';

// The API returns maps on the feed and scalar fields for a single post.
export function feedCard(page, board, env = window) {
    const root = env.StudyUI.clone('feed-post-template');
    const date = root.querySelector('.post-date');
    date.href = '/board/view?id=' + board.id;
    date.textContent = new Date(board.registerTime).toLocaleDateString('ko-KR');
    date.setAttribute('aria-label', date.textContent + ' 게시글 상세 보기');
    bindCard(root, board, {
        email: page.email,
        bookmarked: page.bookmarkedIds?.includes(board.id),
        reaction: page.reaction?.[board.id],
        like: page.like?.[board.id],
        like_count: page.like_count?.[board.id],
        comment_count: page.comment_count?.[board.id],
    }, {env});
    return root;
}

function preview(board, {clone, won}) {
    const link = clone('board-preview-template');
    link.href = '/board/view?id=' + encodeURIComponent(board.id);
    link.querySelector('.post-lock').textContent = '유료 게시글 · 사진 ' + board.photoCount + '장';
    link.querySelector('strong').textContent = board.preview;
    link.querySelector('.post-price').textContent = won(board.price) + ' · 구매하러 가기 →';
    return link;
}

function tools(id, saved, env) {
    const group = env.StudyUI.clone('board-tools-template');
    group.querySelector('.board-task-icon').href = '/todo?boardId=' + id;
    group.querySelector('.board-share-icon').dataset.boardShare = id;
    const bookmark = group.querySelector('.board-bookmark-icon');
    bookmark.dataset.boardBookmark = id;
    updateBookmark(bookmark, saved);
    return group;
}

export function bindCard(root, board, data, {env, modal = false, returnUrl = ''}) {
    const {clone} = env.StudyUI;
    const {member, id} = board;
    const owner = member.email === data.email;
    const find = selector => root.querySelector(selector);
    const profile = find('[data-profile]');
    profile.href = '/member/search/detail?email=' + encodeURIComponent(member.email);
    profile.querySelector('img').src = member.profile;
    for (const name of root.querySelectorAll('[data-author]')) name.textContent = member.name;

    const report = find('.report-button');
    if (owner) report.remove();
    else {
        report.href = '/report?targetType=BOARD&targetId=' + encodeURIComponent(id)
            + (returnUrl ? '&returnUrl=' + encodeURIComponent(returnUrl) : '');
    }
    if (board.locked) {
        root.replaceChildren(modal ? profile : find('header'), preview(board, env.StudyUI));
        // The feed keeps its header, but the profile modal's report link lives in the removed toolbar.
        if (modal && !owner) root.append(report);
        return;
    }
    if (board.price > 0) {
        const label = clone('board-paid-template');
        label.querySelector(owner ? '[data-purchase]' : '[data-sale]').remove();
        label.querySelector('[data-price]').textContent = env.StudyUI.won(board.price);
        find('[data-paid]').replaceWith(label);
    } else find('[data-paid]').remove();

    const content = find('pre');
    if (board.content || modal) content.textContent = board.content || '';
    else content.remove();
    bindGallery(find('[data-gallery]'), board, modal, env);
    bindActions(root, board, data, owner, modal, env);
}

function bindGallery(slot, board, modal, env) {
    const {member, id} = board;
    if (board.img.length) {
        const gallery = env.StudyUI.clone('board-gallery-template');
        if (modal) gallery.className = 'modal-image-box board-gallery';
        const image = gallery.querySelector('img');
        image.id = modal ? 'modalMainImage' : 'main_img' + id;
        if (!modal) image.loading = 'lazy';
        image.alt = member.name + '님의 게시글 사진';
        image.src = board.img[0].imgSrc;
        bindBoardGallery(gallery, id, board.img, modal, env);
        slot.replaceWith(gallery);
    } else slot.remove();
}

function bindActions(root, {member, id}, data, owner, modal, env) {
    const find = selector => root.querySelector(selector);
    const support = find('[data-support]');
    if (!owner && member.acceptsSupport && member.id) {
        support.href = '/account/payments?support=' + member.id + '&board=' + id;
    } else support.remove();
    const actions = tools(id, data.bookmarked === true, env);
    if (modal) find('[data-tools]').replaceWith(...actions.children);
    else {
        // The feed places the bookmark at the outside edge of its toolbar.
        const bookmark = actions.querySelector('.board-bookmark-icon');
        bookmark.remove();
        actions.append(bookmark);
        find('[data-tools]').replaceWith(actions);
    }
    const mine = data.reaction || (data.like ? '❤️' : '');
    find('[data-reaction]').replaceWith(boardReactionControl(id, mine, !owner && member.id, env));
    find('[data-likes]').dataset.likes = id;
    find('.icon').id = 'comment' + id;
    for (const button of root.querySelectorAll('[data-comments]')) {
        button.dataset.comments = id;
    }
    const likes = find('[data-like-count]');
    likes.id = 'like_cnt' + id;
    likes.textContent = data.like_count ?? 0;
    const comments = find('[data-comment-count]');
    comments.id = 'comment_cnt' + id;
    comments.textContent = data.comment_count ?? 0;
}
