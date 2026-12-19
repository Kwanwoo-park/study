(function (global) {
    function initFavoriteModal() {
        const modal = document.getElementById('favoriteModal');
        const list = bindMemberList(document.getElementById('favoriteModalBody'), {
            type: 'favorite', modal: true,
            rowClass: 'favorite-modal-item',
            rowHtml: ({image, href, name, email, button}) => `
                <div class="favorite-modal-profile-row">
                    <img src="${image}" class="favorite-modal-profile-img" alt="profile">
                    <a class="favorite-modal-profile-link" href="${href}">${name}</a>
                    <span class="favorite-modal-text">${email}</span>
                    ${button ? `<div class="favorite-modal-actions">${button}</div>` : ''}
                </div>`
        });

        function restoreFavoriteModal(state) {
            if (state?.favoriteModal && state.boardId) showFavoriteModal(state.boardId);
            else if (list.opened) closeFavoriteModal(true);
        }

        function openFavoriteModal(boardId) {
            const previous = history.state;
            const parentBoardModalId = previous?.boardModal ? previous.boardId : previous?.parentBoardModalId;
            history.pushState({favoriteModal: true, boardId, parentBoardModalId}, '');
            return showFavoriteModal(boardId);
        }

        function showFavoriteModal(boardId) {
            modal.classList.remove('hidden');
            document.body.classList.add('favorite-modal-open');
            return list.open(boardId);
        }

        function closeFavoriteModal(fromPopState = false) {
            modal.classList.add('hidden');
            document.body.classList.remove('favorite-modal-open');
            list.close();
            if (!fromPopState && history.state?.favoriteModal) history.back();
        }

        document.getElementById('favoriteModalOverlay').addEventListener('click', () => closeFavoriteModal());
        document.getElementById('favoriteModalClose').addEventListener('click', () => closeFavoriteModal());
        global.openFavoriteModal = openFavoriteModal;
        global.closeFavoriteModal = closeFavoriteModal;
        window.addEventListener('popstate', event => restoreFavoriteModal(event.state));
        restoreFavoriteModal(history.state);
    }

    global.initFavoriteModal = initFavoriteModal;
})(window);
