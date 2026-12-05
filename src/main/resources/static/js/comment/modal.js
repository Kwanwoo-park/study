(function (global) {
    function initCommentModal() {
        const byId = id => document.getElementById('commentModal' + id);
        const modal = byId('');
        const panel = createCommentPanel({
            list: byId('List'),
            scrollArea: byId('Body'),
            input: byId('Input'),
            submit: byId('Submit'),
            cancel: byId('Cancel'),
            onCount(boardId, count) {
                byId('Title').textContent = `댓글 ${count}개`;
                const counter = document.getElementById('comment_cnt' + boardId);
                if (counter) counter.textContent = count;
            },
        });

        function openCommentModal(boardId) {
            const previous = history.state;
            const parentBoardModalId = previous?.boardModal ? previous.boardId : previous?.parentBoardModalId;
            history.pushState({ commentModal: true, boardId, parentBoardModalId }, '');
            return showCommentModal(boardId);
        }

        function showCommentModal(boardId) {
            const returnUrl = window.location.pathname + window.location.search + window.location.hash;
            modal.classList.remove('hidden');
            document.body.classList.add('comment-modal-open');
            byId('Title').textContent = '댓글';
            return panel.open(boardId, returnUrl);
        }

        function closeCommentModal(fromPopState = false) {
            modal.classList.add('hidden');
            document.body.classList.remove('comment-modal-open');
            panel.close();
            if (!fromPopState && history.state?.commentModal) history.back();
        }

        function restoreCommentModal(state) {
            if (state?.commentModal && state.boardId) showCommentModal(state.boardId);
            else if (!modal.classList.contains('hidden')) closeCommentModal(true);
        }

        byId('Overlay').addEventListener('click', () => closeCommentModal());
        byId('Close').addEventListener('click', () => closeCommentModal());
        global.openCommentModal = openCommentModal;
        global.closeCommentModal = closeCommentModal;

        window.addEventListener('popstate', event => restoreCommentModal(event.state));
        restoreCommentModal(history.state);
    }

    global.initCommentModal = initCommentModal;
})(window);
