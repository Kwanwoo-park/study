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

function fnLike(listId) {
    return changeBoardLike(listId, false);
}

function fnOnlyLike(listId) {
    return changeBoardLike(listId, true);
}

async function changeBoardLike(listId, onlyLike) {
    const icon = document.getElementById('like' + listId);
    const count = document.getElementById('like_cnt' + listId);
    const liked = icon.src.endsWith('ic_favorite.png');
    if (onlyLike && liked) return;

    const action = liked ? 'delete' : 'like';
    try {
        const response = await fetch('/api/favorite/' + action + '?id=' + encodeURIComponent(listId), {
            method: liked ? 'DELETE' : 'POST',
            headers: {'Content-Type': 'application/json; charset=utf-8'},
            credentials: 'include',
        });
        const {result} = await response.json();
        if (result > 0) {
            count.innerText = String(parseInt(count.innerText, 10) + (liked ? -1 : 1));
            icon.src = liked ? '/img/ic_favorite_border.png' : '/img/ic_favorite.png';
        } else if (!onlyLike || result === -10) {
            alert('다시 시도하여주십시오');
        }
    } catch {
        alert('다시 시도하여주십시오.');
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
