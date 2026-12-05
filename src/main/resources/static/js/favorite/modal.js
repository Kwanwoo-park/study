(function (global) {
    const FAVORITE_LIMIT = 10;

    function initFavoriteModal() {
        const modal = document.getElementById('favoriteModal');
        const modalOverlay = document.getElementById('favoriteModalOverlay');
        const modalClose = document.getElementById('favoriteModalClose');
        const modalBody = document.getElementById('favoriteModalBody');

        let view = null;

        modalOverlay.addEventListener('click', () => closeFavoriteModal());
        modalClose.addEventListener('click', () => closeFavoriteModal());

        modalBody.addEventListener('scroll', () => {
            if (modalBody.scrollTop + modalBody.clientHeight >= modalBody.scrollHeight - 10) {
                loadFavorites();
            }
        });

        modalBody.addEventListener('click', event => {
            const button = event.target.closest('[data-action="follow"]');
            if (button) toggleMemberFollow(button);
        });

        function restoreFavoriteModal(state) {
            if (state?.favoriteModal && state.boardId) {
                showFavoriteModal(state.boardId);
            } else if (view) {
                closeFavoriteModal(true);
            }
        }

        function openFavoriteModal(boardId) {
            const previous = history.state;
            const parentBoardModalId = previous?.boardModal ? previous.boardId : previous?.parentBoardModalId;
            history.pushState({ favoriteModal: true, boardId, parentBoardModalId }, '');
            return showFavoriteModal(boardId);
        }

        function showFavoriteModal(boardId) {
            view = { boardId, nextCursor: 1, loading: false };
            modal.classList.remove('hidden');
            document.body.classList.add('favorite-modal-open');
            modalBody.innerHTML = '';
            return loadFavorites();
        }

        function closeFavoriteModal(fromPopState = false) {
            modal.classList.add('hidden');
            modalBody.innerHTML = '';
            document.body.classList.remove('favorite-modal-open');
            view = null;

            if (!fromPopState && history.state?.favoriteModal) {
                history.back();
            }
        }

        async function loadFavorites() {
            const current = view;
            if (!current?.boardId || current.loading || !current.nextCursor) return;
            current.loading = true;

            try {
                const response = await fetch(`/api/favorite/list?id=${current.boardId}&cursor=${current.nextCursor - 1}&limit=${FAVORITE_LIMIT}`, {
                    credentials: 'include',
                });
                const json = await response.json();
                if (view !== current) return;

                if (json.result < 0) {
                    alert('다시 시도하여주십시오');
                    return;
                }

                renderFavorite(json);
                current.nextCursor = json.nextCursor;
            } catch (error) {
                if (view !== current) return;
                console.error(error);
                alert('다시 시도하여주십시오');
            } finally {
                current.loading = false;
            }
        }

        function renderFavorite(data) {
            if (data.list.length === 0 && modalBody.children.length === 0) {
                modalBody.innerHTML = '<div>아직 좋아요를 누른 회원이 없습니다</div>';
                return;
            }

            let list = modalBody.querySelector('.favorite-modal-list');
            if (!list) {
                list = document.createElement('ul');
                list.className = 'favorite-modal-list';
                modalBody.append(list);
            }

            data.list.forEach((item) => {
                const li = document.createElement('li');
                li.className = 'favorite-modal-item';
                li.innerHTML = `
                    <div class="favorite-modal-profile-row">
                        <img src="${escapeHtml(item.member.profile)}" class="favorite-modal-profile-img" alt="profile">
                        <a class="favorite-modal-profile-link" href="/member/search/detail?email=${encodeURIComponent(item.member.email)}">${escapeHtml(item.member.name)}</a>
                        <span class="favorite-modal-text">${escapeHtml(item.member.email)}</span>
                        ${item.member.email !== data.email ? `
                            <div class="favorite-modal-actions">
                                <button type="button" class="btn btn-success" data-action="follow" data-email="${escapeHtml(item.member.email)}">${data.following[item.id] ? 'Unfollow' : 'Follow'}</button>
                            </div>
                        ` : ''}
                    </div>
                `;
                list.append(li);
            });
        }

        function escapeHtml(value) {
            return String(value)
                .replaceAll('&', '&amp;')
                .replaceAll('<', '&lt;')
                .replaceAll('>', '&gt;')
                .replaceAll('"', '&quot;')
                .replaceAll("'", '&#39;');
        }

        global.openFavoriteModal = openFavoriteModal;
        global.closeFavoriteModal = closeFavoriteModal;

        window.addEventListener('popstate', event => restoreFavoriteModal(event.state));
        restoreFavoriteModal(history.state);
    }

    global.initFavoriteModal = initFavoriteModal;
})(window);
