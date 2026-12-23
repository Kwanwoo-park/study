function paidBoardPreview(board) {
    const card = document.createElement('a');
    card.className = 'post-paywall';
    card.href = '/board/view?id=' + encodeURIComponent(board.id);
    const label = document.createElement('span');
    label.className = 'post-lock';
    label.textContent = '유료 게시글 · 사진 ' + board.photoCount + '장';
    const intro = document.createElement('strong');
    intro.textContent = board.preview;
    const price = document.createElement('span');
    price.className = 'post-price';
    price.textContent = board.price.toLocaleString('ko-KR') + '원 · 구매하러 가기 →';
    card.append(label, intro, price);
    return card;
}

function fnLeft(listId, imageArr, skipAnimation) {
    moveBoardImage(listId, imageArr, -1, skipAnimation);
}

function fnRight(listId, imageArr, skipAnimation) {
    moveBoardImage(listId, imageArr, 1, skipAnimation);
}

function moveBoardImage(listId, imageArr, direction, skipAnimation) {
    if (imageArr.length < 2) return;
    const mainImage = document.getElementById('main_img' + listId);
    const imgId = document.getElementById('img' + listId);
    const nextIndex = Number(imgId.value) + direction;
    if (nextIndex < 0 || nextIndex >= imageArr.length) return;
    if (!skipAnimation && animateImageSwipe(mainImage, direction < 0 ? 'previous' : 'next')) return;
    mainImage.src = imageArr[nextIndex].imgSrc;
    imgId.value = nextIndex;
    document.getElementById('imageCounter' + listId).innerText = `${nextIndex + 1} / ${imageArr.length}`;
    document.getElementById('left' + listId).classList.toggle('is-invisible', nextIndex === 0);
    document.getElementById('right' + listId).classList.toggle('is-invisible', nextIndex === imageArr.length - 1);
    preloadAdjacentImages(imageArr, nextIndex);
}

function enableBoardImageSwipe(listId, imageArr) {
    if (imageArr.length < 2) return;
    const mainImage = document.getElementById('main_img' + listId);
    const imgId = document.getElementById('img' + listId);

    initImageSwipe(mainImage, {
        canPrevious: () => Number(imgId.value) > 0,
        canNext: () => Number(imgId.value) < imageArr.length - 1,
        getPreviousSource: () => imageArr[Number(imgId.value) - 1].imgSrc,
        getNextSource: () => imageArr[Number(imgId.value) + 1].imgSrc,
        onPrevious: () => fnLeft(listId, imageArr, true),
        onNext: () => fnRight(listId, imageArr, true),
    });
}

const pendingBoardReactions = new Set();

function boardReactionControl(id, mine, author) {
    const group = document.createElement('span');
    group.className = 'board-reaction';
    const main = document.createElement('button');
    main.type = 'button';
    main.id = 'like' + id;
    main.onclick = () => fnLike(id);
    showBoardReaction(main, mine);

    const choose = document.createElement('button');
    choose.type = 'button';
    choose.className = 'board-reaction-toggle';
    choose.setAttribute('aria-haspopup', 'dialog');
    choose.setAttribute('aria-label', '이모지 반응 선택');
    choose.title = '이모지 반응 선택';
    choose.onclick = () => {
        if (pendingBoardReactions.has(String(id))) return;
        window.studyReactions('board', id, author, data => {
            if (document.getElementById(main.id) === main) renderBoardReactions(id, data);
        });
    };
    group.append(main, choose);
    return group;
}

function showBoardReaction(button, emoji) {
    button.dataset.reaction = emoji || '';
    button.textContent = emoji || '♡';
    button.title = emoji ? emoji + ' 반응 취소' : '좋아요';
    button.setAttribute('aria-label', button.title);
    button.setAttribute('aria-pressed', String(Boolean(emoji)));
}

function renderBoardReactions(id, data) {
    showBoardReaction(document.getElementById('like' + id), data.mine);
    document.getElementById('like_cnt' + id).textContent =
        String(Object.values(data.counts).reduce((sum, count) => sum + count, 0));
}

function fnOnlyLike(id) {
    return fnLike(id, true);
}

async function fnLike(id, onlyLike = false) {
    const button = document.getElementById('like' + id);
    const selected = button?.dataset.reaction;
    const key = String(id);
    if (!button || (onlyLike && selected) || pendingBoardReactions.has(key)) return;
    pendingBoardReactions.add(key);
    try {
        const data = await Study.api('/reactions/board/' + encodeURIComponent(key)
            + '?emoji=' + encodeURIComponent(selected ? '' : '❤️'), 'PUT');
        if (document.getElementById('like' + id) === button) renderBoardReactions(id, data);
    } catch (error) {
        Study.notify(error);
    } finally {
        pendingBoardReactions.delete(key);
    }
}

function fnComment(listId) {
    openCommentModal(listId);
}

function fnHref(listId) {
    openFavoriteModal(listId);
}

function fnReportBoard(listId) {
    window.location.href = `/report?targetType=BOARD&targetId=${encodeURIComponent(listId)}`;
}

function fnProfile(email) {
    window.location.href = '/member/search/detail?email=' + encodeURIComponent(email);
}
