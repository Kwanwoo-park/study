import {initBoardContent} from '../board/content.mjs';
import {createBoardEditor} from '../board/editor.mjs';
import {bindCard} from '../board/card.mjs';

export function initMemberBoardModal(env) {
    const {document, location, history} = env;
    const modal = document.getElementById('boardModal');
    const modalBody = document.getElementById('boardModalBody');
    const modalOverlay = document.getElementById('boardModalOverlay');
    const modalClose = document.getElementById('boardModalClose');
    const boardPrevBtn = document.getElementById('boardPrevBtn');
    const boardNextBtn = document.getElementById('boardNextBtn');

    const basePageUrl = `${location.pathname}${location.search}${location.hash}`;
    let modalOpen = false;
    let currentBoardId = null;
    let currentPrevBoardId = 0;
    let currentNextBoardId = 0;
    const detail = env.StudyClient.latestRead();

    modalOverlay.addEventListener('click', () => closeBoardModal());
    modalClose.addEventListener('click', () => closeBoardModal());

    function restoreBoardModal(state) {
        const boardId = state?.boardModal ? state.boardId : state?.parentBoardModalId;
        if (boardId) {
            if (currentBoardId !== boardId) showBoardModal(boardId);
        } else if (modalOpen) {
            closeBoardModal(true);
        }
    }

    async function openBoardModal(boardId, push = true) {
        if (!await showBoardModal(boardId)) return;

        const state = { boardModal: true, boardId };
        // Keep the source page URL so it can recreate the modal on history traversal.
        if (push) history.pushState(state, '');
        else history.replaceState(state, '');
    }

    async function showBoardModal(boardId) {
        const signal = detail.start();

        try {
            currentBoardId = null;
            currentPrevBoardId = 0;
            currentNextBoardId = 0;
            updateBoardNavigation();
            modalBody.replaceChildren();
            modal.classList.remove('hidden');
            document.body.classList.add('modal-open');
            modalOpen = true;

            const json = await env.StudyClient.getJson('/api/board/detail?id=' + encodeURIComponent(boardId), {signal});

            if (signal.aborted) return;

            if (json.result !== 10) {
                env.alert('다시 시도하여주십시오');
                closeBoardModal(true);
                return;
            }

            currentBoardId = json.board.id;
            currentPrevBoardId = json.previous;
            currentNextBoardId = json.next;

            drawBoardModal(json);
            updateBoardNavigation();
            return true;
        } catch (error) {
            if (signal.aborted || error.name === 'AbortError') return;
            console.error(error);
            env.alert('다시 시도하여주십시오');
            closeBoardModal(true);
        }
    }

    function closeBoardModal(fromPopState = false) {
        detail.cancel();
        modal.classList.add('hidden');
        modalBody.replaceChildren();
        document.body.classList.remove('modal-open');

        modalOpen = false;
        currentBoardId = null;
        currentPrevBoardId = 0;
        currentNextBoardId = 0;

        if (!fromPopState && history.state && history.state.boardModal) {
            history.back();
        }
    }

    function drawBoardModal(data) {
        const {board} = data;
        const post = env.StudyUI.clone('profile-post-template');
        bindCard(post, board, data, {env, modal: true, returnUrl: basePageUrl});
        if (!board.locked) {
            const owner = board.member.email === data.email;
            if (owner || data.isAdmin === true) bindEditor(post, board, owner);
            else {
                post.querySelector('.editDiv').remove();
                post.querySelector('#modalEditContent').remove();
            }
            const date = post.querySelector('time');
            date.dateTime = board.registerTime;
            date.textContent = new Date(board.registerTime).toLocaleDateString('ko-KR', {dateStyle: 'long'});
        }
        modalBody.replaceChildren(post);
        if (post.querySelector('.editDiv')) editor.bind(board.id);
        initBoardContent(post.querySelector('#modalContent'), env);
    }

    function bindEditor(post, board, owner) {
        const control = post.querySelector('#modalEditVisibility');
        control.defaultChecked = control.checked = board.visibility !== 'PRIVATE';
        post.querySelector('#modalEditContent').value = board.content;
        post.querySelector('#modalDelete').dataset.permanent = String(!owner);
    }

    function updateBoardNavigation() {
        boardPrevBtn.classList.toggle('hidden', !currentPrevBoardId);
        boardNextBtn.classList.toggle('hidden', !currentNextBoardId);
    }

    boardPrevBtn.addEventListener('click', (e) => {
        e.stopPropagation();
        if (currentPrevBoardId) {
            openBoardModal(currentPrevBoardId, false);
        }
    });

    boardNextBtn.addEventListener('click', (e) => {
        e.stopPropagation();
        if (currentNextBoardId) {
            openBoardModal(currentNextBoardId, false);
        }
    });

    const editor = createBoardEditor({
        prefix: 'modal',
        afterUpdate(boardId) {
            if (currentBoardId === boardId) showBoardModal(boardId);
        },
        afterDelete() {
            closeBoardModal(true);
            // Reload the profile without restoring the deleted post from this entry.
            history.replaceState(null, '', basePageUrl);
            location.reload();
        },
    }, env);

    env.addEventListener('popstate', event => restoreBoardModal(event.state));
    restoreBoardModal(history.state);
    return {openBoardModal, closeBoardModal};
}
