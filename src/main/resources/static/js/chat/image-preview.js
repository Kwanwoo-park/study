(function () {
    const modal = document.getElementById('chatImageModal');
    const image = document.getElementById('chatImageModalImg');
    const close = modal.querySelector('.chat-image-modal-close');
    const previous = document.getElementById('chatImageModalPrev');
    const next = document.getElementById('chatImageModalNext');
    let sources = [];
    let index = 0;
    let returnFocus;

    function normalizeSources(images) {
        if (!Array.isArray(images)) return [];
        return images.map(item => typeof item === 'string' ? item : item?.imgSrc).filter(Boolean);
    }

    function render() {
        const multiple = sources.length > 1;
        image.src = sources[index];
        preloadAdjacentImages(sources, index);
        previous.classList.toggle('is-hidden', !multiple);
        next.classList.toggle('is-hidden', !multiple);
        previous.disabled = index === 0;
        next.disabled = index === sources.length - 1;
    }

    function openPreview(images, initialIndex = 0) {
        const available = normalizeSources(images);
        if (!available.length) return;

        returnFocus = document.activeElement;
        sources = available;
        index = Math.min(Math.max(initialIndex || 0, 0), sources.length - 1);
        render();
        modal.classList.remove('is-hidden');
        document.body.classList.add('chat-image-modal-open');
        close.focus();
    }

    function closePreview() {
        modal.classList.add('is-hidden');
        image.removeAttribute('src');
        sources = [];
        index = 0;
        document.body.classList.remove('chat-image-modal-open');
        if (returnFocus?.isConnected) returnFocus.focus();
        returnFocus = null;
        window.dispatchEvent(new Event('chat:image-preview-closed'));
    }

    function move(offset, animate = true) {
        const destination = index + offset;
        if (destination < 0 || destination >= sources.length) return;
        if (animate && animateImageSwipe(image, offset < 0 ? 'previous' : 'next')) return;

        index = destination;
        render();
    }

    function keepFocusInPreview(event) {
        const controls = modal.querySelectorAll('button:not(:disabled):not(.is-hidden)');
        const first = controls[0];
        const last = controls[controls.length - 1];
        const boundary = event.shiftKey ? first : last;
        if (document.activeElement !== boundary) return;

        event.preventDefault();
        (event.shiftKey ? last : first).focus();
    }

    function handleKey(event) {
        if (modal.classList.contains('is-hidden')) return;

        switch (event.key) {
            case 'Escape':
                event.preventDefault();
                event.stopImmediatePropagation();
                closePreview();
                break;
            case 'ArrowLeft': move(-1); break;
            case 'ArrowRight': move(1); break;
            case 'Tab': keepFocusInPreview(event); break;
        }
    }

    function configureThumbnail(thumbnail, images, initialIndex) {
        const show = () => openPreview(images, initialIndex);
        thumbnail.tabIndex = 0;
        thumbnail.setAttribute('role', 'button');
        thumbnail.setAttribute('aria-label', 'open image preview');
        thumbnail.addEventListener('click', show);
        thumbnail.addEventListener('keydown', event => {
            if (event.key !== 'Enter' && event.key !== ' ') return;
            event.preventDefault();
            show();
        });
    }

    close.addEventListener('click', closePreview);
    previous.addEventListener('click', () => move(-1));
    next.addEventListener('click', () => move(1));
    modal.addEventListener('click', event => {
        if (event.target === modal) closePreview();
    });
    document.addEventListener('keydown', handleKey);
    initImageSwipe(image, {
        canPrevious: () => index > 0,
        canNext: () => index < sources.length - 1,
        getPreviousSource: () => sources[index - 1],
        getNextSource: () => sources[index + 1],
        onPrevious: () => move(-1, false),
        onNext: () => move(1, false),
    });

    window.openChatImageModal = openPreview;
    window.closeChatImageModal = closePreview;
    window.chatImagePreview = {normalizeSources, configureThumbnail};
})();
