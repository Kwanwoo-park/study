// Keep the index with this gallery, including when a profile modal has already moved on.
export function bindBoardGallery(gallery, id, images, modal = false, env = window) {
    const {preloadAdjacentImages, animateImageSwipe, initImageSwipe, StudyUI} = env;
    const image = gallery.querySelector('img');
    const sources = images.map(item => StudyUI.isVideoSource(item.imgSrc) ? null : item.imgSrc);
    let video;
    let unavailable;
    function show(index) {
        if (video) {
            StudyUI.releaseVideo(video);
            video.remove();
            unavailable.remove();
            video = null;
        }
        if (sources[index]) {
            image.hidden = false;
            image.src = sources[index];
            return;
        }
        image.hidden = true;
        const url = images[index].imgSrc;
        video = StudyUI.videoPlayer('게시글 동영상');
        video.className = 'board-gallery-image';
        video.poster = '/img/board-video.svg';
        unavailable = StudyUI.el('a', {class: 'board-video-fallback', hidden: true, href: url, download: ''},
            '재생할 수 없어요. 동영상 내려받기');
        video.addEventListener('error', event => {
            if (event.target === video) unavailable.hidden = false;
        });
        video.src = url;
        gallery.append(video, unavailable);
    }
    show(0);
    image.addEventListener('dblclick', () => toggleReaction(id, true, env));
    const previous = gallery.querySelector('[data-previous]');
    const next = gallery.querySelector('[data-next]');
    const counter = gallery.querySelector('.image-counter');
    if (images.length < 2) {
        previous?.remove();
        next?.remove();
        counter?.remove();
        return;
    }
    let index = 0;
    const disabled = modal ? 'is-disabled' : 'is-invisible';
    if (modal) {
        previous.className = 'modal-image-arrow left';
        next.className = 'modal-image-arrow right';
        counter.className = 'modal-image-counter';
    } else {
        previous.id = 'left' + id;
        next.id = 'right' + id;
        counter.id = 'imageCounter' + id;
    }
    function update() {
        previous.disabled = index === 0;
        next.disabled = index === images.length - 1;
        previous.classList.toggle(disabled, previous.disabled);
        next.classList.toggle(disabled, next.disabled);
        counter.textContent = `${index + 1} / ${images.length}`;
        preloadAdjacentImages(sources, index);
    }
    function move(delta, animate) {
        if (!images[index + delta]) return;
        if (!video && animate && animateImageSwipe(image, delta < 0 ? 'previous' : 'next')) return;
        index += delta;
        show(index);
        update();
    }
    previous.addEventListener('click', () => move(-1, true));
    next.addEventListener('click', () => move(1, true));
    initImageSwipe(image, {
        canPrevious: () => index > 0,
        canNext: () => index < images.length - 1,
        getPreviousSource: () => sources[index - 1],
        getNextSource: () => sources[index + 1],
        onPrevious: () => move(-1, false),
        onNext: () => move(1, false),
    });
    update();
}

const pendingBoardReactions = new Set();

export function boardReactionControl(id, mine, author, env = window) {
    const {document} = env;
    const group = document.createElement('span');
    group.className = 'board-reaction';
    const main = document.createElement('button');
    main.type = 'button';
    main.id = 'like' + id;
    main.onclick = () => toggleReaction(id, false, env);
    showBoardReaction(main, mine);

    const choose = document.createElement('button');
    choose.type = 'button';
    choose.className = 'board-reaction-toggle';
    choose.setAttribute('aria-haspopup', 'dialog');
    choose.setAttribute('aria-label', '이모지 반응 선택');
    choose.title = '이모지 반응 선택';
    choose.onclick = () => {
        if (pendingBoardReactions.has(String(id))) return;
        env.studyReactions('board', id, author, data => {
            if (document.getElementById(main.id) === main) renderBoardReactions(id, data, env);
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

export function renderBoardReactions(id, data, env = window) {
    const {document} = env;
    showBoardReaction(document.getElementById('like' + id), data.mine);
    document.getElementById('like_cnt' + id).textContent =
        String(Object.values(data.counts).reduce((sum, count) => sum + count, 0));
}

export async function toggleReaction(id, onlyLike = false, env = window) {
    const {document, Study} = env;
    const button = document.getElementById('like' + id);
    const selected = button?.dataset.reaction;
    const key = String(id);
    if (!button || (onlyLike && selected) || pendingBoardReactions.has(key)) return;
    pendingBoardReactions.add(key);
    try {
        const data = await Study.api('/reactions/board/' + encodeURIComponent(key)
            + '?emoji=' + encodeURIComponent(selected ? '' : '❤️'), 'PUT');
        if (document.getElementById('like' + id) === button) renderBoardReactions(id, data, env);
    } catch (error) {
        Study.notify(error);
    } finally {
        pendingBoardReactions.delete(key);
    }
}
