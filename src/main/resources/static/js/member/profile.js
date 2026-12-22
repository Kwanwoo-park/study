(() => {
    const container = document.querySelector('.container');
    const grid = document.querySelector('.imgGrid');
    const email = container.dataset.memberEmail;

    initMemberBoardModal();
    initCommentModal();
    initFavoriteModal();
    initFollowerModal();
    initFollowingModal();

    const actions = document.querySelector('.profileActions');
    const toggle = document.querySelector('.profileMenuToggle');
    toggle.addEventListener('click', event => {
        event.stopPropagation();
        toggle.setAttribute('aria-expanded', String(actions.classList.toggle('open')));
    });
    function closeMenu() {
        actions.classList.remove('open');
        toggle.setAttribute('aria-expanded', 'false');
    }
    document.addEventListener('click', event => {
        if (!actions.contains(event.target) || event.target.closest('a[href]')) closeMenu();
    });
    window.addEventListener('pagehide', closeMenu);

    window.addEventListener('load', () => bindBoardPager(container, {
        path: '/api/board/member/detail',
        params: {email, limit: 30},
        render: renderGallery,
    }));

    function renderGallery({boards}) {
        for (const board of boards) {
            const tile = document.createElement('button');
            tile.type = 'button';
            tile.className = 'board-gallery';
            const firstPhoto = board.img?.[0]?.imgSrc;
            if (board.locked) {
                tile.classList.add('locked-tile');
                const label = document.createElement('span');
                label.className = 'post-lock';
                label.textContent = board.price.toLocaleString('ko-KR') + '원';
                tile.setAttribute('aria-label', '유료 게시글 ' + label.textContent + ' ' + board.preview);
                tile.append(label);
            } else if (firstPhoto) {
                tile.setAttribute('aria-label', '게시글 보기');
                const preview = document.createElement('img');
                preview.className = 'board-gallery-image';
                preview.id = `main_img${board.id}`;
                preview.alt = '';
                preview.loading = 'lazy';
                preview.src = firstPhoto;
                tile.append(preview);
            } else {
                tile.textContent = '게시글 보기';
            }
            tile.addEventListener('click', () => openBoardModal(board.id));
            grid.append(tile);
        }
    }
})();
