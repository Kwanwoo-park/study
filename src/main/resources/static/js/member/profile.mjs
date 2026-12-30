import {bindDiscussion, memberModal} from '../board/discussion.mjs';
import {bindBoardPager} from '../board/pager.mjs';
import {initMemberBoardModal} from './board-modal.mjs';

export function bindProfileMenu(window) {
    const {document} = window;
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
}

function startProfile() {
    const container = document.querySelector('.container');
    const grid = document.querySelector('.imgGrid');
    const email = container.dataset.memberEmail;

    const {openBoardModal} = initMemberBoardModal(window);
    bindDiscussion();
    for (const button of container.querySelectorAll('[data-follow-list]')) {
        const modal = memberModal(button.dataset.followList);
        button.addEventListener('click', () => modal.open(email));
    }

    bindProfileMenu(window);

    bindBoardPager(container, {
        list: grid,
        path: '/api/board/member/detail',
        params: {email, limit: 30},
        render: renderGallery,
    });

    function renderGallery({boards}) {
        for (const board of boards) {
            const tile = StudyUI.clone('profile-tile-template');
            const preview = tile.querySelector('img');
            const price = tile.querySelector('.post-lock');
            if (board.locked) {
                preview.remove();
                tile.classList.add('locked-tile');
                price.textContent = StudyUI.won(board.price);
                tile.setAttribute('aria-label', '유료 게시글 ' + price.textContent + ' ' + board.preview);
            } else if (board.img?.[0]?.imgSrc) {
                price.remove();
                preview.id = 'main_img' + board.id;
                const thumbnail = StudyUI.mediaThumbnail(board.img[0].imgSrc);
                preview.src = thumbnail.src;
                if (thumbnail.alt) tile.setAttribute('aria-label', '동영상 게시글 보기');
            } else {
                tile.textContent = '게시글 보기';
            }
            tile.addEventListener('click', () => openBoardModal(board.id));
            grid.append(tile);
        }
    }
}

if (typeof window !== 'undefined') startProfile();
