(function (global) {
    function initMemberBoardModal() {
        const modal = document.getElementById('boardModal');
        const modalBody = document.getElementById('boardModalBody');
        const modalOverlay = document.getElementById('boardModalOverlay');
        const modalClose = document.getElementById('boardModalClose');
        const boardPrevBtn = document.getElementById('boardPrevBtn');
        const boardNextBtn = document.getElementById('boardNextBtn');

        const basePageUrl = `${window.location.pathname}${window.location.search}${window.location.hash}`;
        let modalOpen = false;
        let currentBoardData = null;
        let currentPrevBoardId = 0;
        let currentNextBoardId = 0;
        let currentImageIndex = 0;
        let boardFetchController = null;
        let renderVersion = 0;

        modalOverlay.addEventListener('click', () => closeBoardModal());
        modalClose.addEventListener('click', () => closeBoardModal());

        function restoreBoardModal(state) {
            const boardId = state?.boardModal ? state.boardId : state?.parentBoardModalId;
            if (boardId) {
                if (currentBoardData?.id !== boardId) showBoardModal(boardId);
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
            const version = ++renderVersion;
            boardFetchController?.abort();
            boardFetchController = new AbortController();

            try {
                currentBoardData = null;
                currentPrevBoardId = 0;
                currentNextBoardId = 0;
                updateBoardNavigation();
                modalBody.innerHTML = '';
                modal.classList.remove('hidden');
                document.body.classList.add('modal-open');
                modalOpen = true;

                const response = await fetch(`/api/board/detail?id=${boardId}`, {
                    credentials: "include",
                    signal: boardFetchController.signal,
                });

                const json = await response.json();

                if (version !== renderVersion) return;

                if (json.result !== 10) {
                    alert("다시 시도하여주십시오");
                    closeBoardModal(true);
                    return;
                }

                currentBoardData = json.board;
                currentPrevBoardId = json.previous;
                currentNextBoardId = json.next;
                currentImageIndex = 0;

                drawBoardModal(json);
                updateBoardNavigation();
                return true;
            } catch (error) {
                if (version !== renderVersion || error.name === 'AbortError') return;
                console.error(error);
                alert("다시 시도하여주십시오");
                closeBoardModal(true);
            }
        }

        function closeBoardModal(fromPopState = false) {
            renderVersion += 1;
            if (boardFetchController) {
                boardFetchController.abort();
                boardFetchController = null;
            }

            modal.classList.add('hidden');
            modalBody.innerHTML = '';
            document.body.classList.remove('modal-open');

            modalOpen = false;
            currentBoardData = null;
            currentPrevBoardId = 0;
            currentNextBoardId = 0;
            currentImageIndex = 0;

            if (!fromPopState && history.state && history.state.boardModal) {
                history.back();
            }
        }

        function drawBoardModal(data) {
            const board = data.board;
            const registeredAt = new Date(board.registerTime);
            const createdDate = `${registeredAt.getFullYear()}년 ${registeredAt.getMonth() + 1}월 ${registeredAt.getDate()}일`;
            const imageList = board.img;
            const canEdit = board.member.email === data.email;
            const liked = data.like;
            const saved = data.bookmarked === true;
            const hasMultipleImages = imageList.length > 1;
            global.preloadAdjacentImages(imageList, currentImageIndex);

            modalBody.innerHTML = `
                ${canEdit ? renderBoardEditor(board) : ''}
                <div class="modal-profile" onclick="fnProfile('${escapeHtml(board.member.email)}')">
                    <img class="modal-profile-img" src="${board.member.profile}">
                    <span>${escapeHtml(board.member.name)}</span>
                </div>

                ${imageList.length ? renderBoardGallery(board.id, imageList) : ''}

                <div class="modal-info">
                    <div class="icon-box">
                        <img id="like${board.id}" src="/img/${liked ? 'ic_favorite.png' : 'ic_favorite_border.png'}" class="icon" onclick="fnLike(${board.id})">
                        <img id="comment${board.id}" src="/img/ic_chat_black.png" class="icon" onclick="fnComment(${board.id})">
                        <button type="button" class="board-bookmark-icon" data-board-bookmark="${board.id}"
                                data-saved="${saved}" aria-label="나만 저장" aria-pressed="${saved}"
                                title="${saved ? '저장 취소' : '나만 저장'}"></button>
                        <a class="btn btn-outline-secondary btn-sm" href="/todo?boardId=${board.id}">할 일로 저장</a>
                        ${!canEdit ? `<a class="btn btn-outline-danger btn-sm report-button" href="/report?targetType=BOARD&targetId=${encodeURIComponent(board.id)}&returnUrl=${encodeURIComponent(basePageUrl)}">신고</a>` : ''}
                    </div>

                    <div class="like" onclick="fnHref(${board.id})">
                        <label class="form-label">좋아요</label>
                        <label class="form-label" id="like_cnt${board.id}">${data.like_count}</label>
                        <label class="form-label">개</label>
                    </div>

                    <span class="name">${escapeHtml(board.member.name)}</span>
                    <pre class="modal-content-pre" id="modalContent">${escapeHtml(board.content)}</pre>
                    <textarea class="form-control" rows="5" id="modalEditContent" style="display: none;">${escapeHtml(board.content)}</textarea>

                    <div class="comment" onclick="fnComment(${board.id})">
                        <label class="form-label">댓글</label>
                        <label class="form-label" id="comment_cnt${board.id}">${data.comment_count}</label>
                        <label class="form-label">개 모두 보기</label>
                    </div>
                    <time class="modal-created-date" datetime="${escapeHtml(board.registerTime)}" aria-label="작성 일자">${createdDate}</time>
                </div>
            `;

            global.initBoardContent(document.getElementById('modalContent'));
            const modalMainImage = document.getElementById('modalMainImage');
            if (hasMultipleImages) {
                global.initImageSwipe(modalMainImage, {
                    canPrevious: () => currentImageIndex > 0,
                    canNext: () => currentImageIndex < imageList.length - 1,
                    getPreviousSource: () => imageList[currentImageIndex - 1].imgSrc,
                    getNextSource: () => imageList[currentImageIndex + 1].imgSrc,
                    onPrevious: () => modalImageLeft(null, true),
                    onNext: () => modalImageRight(null, true),
                });
            }
        }

        function renderBoardEditor(board) {
            const isPrivate = board.visibility === 'PRIVATE';
            return `
                <div class="editDiv">
                    <span onclick="fnEditModal()">Edit</span>
                    <span onclick="fnEditCompleteModal(${board.id})" id="modalComplete" style="display: none;">Complete</span>
                    <br>
                    <span onclick="fnDeleteModal(${board.id})" id="modalDelete">Delete</span>
                    <button type="button"
                            id="modalVisibilityEditButton"
                            class="btn btn-outline-primary btn-sm"
                            onclick="fnModalVisibilityEdit()">
                        공개 설정: ${isPrivate ? '비공개' : '공개'}
                    </button>
                    <div id="modalVisibilityEditPanel" class="modal-visibility-panel is-hidden">
                        <label for="modalEditVisibility">공개 설정</label>
                        <select id="modalEditVisibility" class="form-control">
                            <option value="PRIVATE" ${isPrivate ? 'selected' : ''}>비공개</option>
                            <option value="PUBLIC" ${!isPrivate ? 'selected' : ''}>공개</option>
                        </select>
                        <div class="modal-visibility-actions">
                            <button type="button"
                                    id="modalVisibilitySaveButton"
                                    class="btn btn-primary btn-sm"
                                    onclick="fnSaveModalVisibility(${board.id})">저장</button>
                            <button type="button"
                                    id="modalVisibilityCancelButton"
                                    class="btn btn-outline-secondary btn-sm"
                                    onclick="fnModalVisibilityCancel()">취소</button>
                        </div>
                    </div>
                </div>
            `;
        }

        function renderBoardGallery(boardId, images) {
            const currentImage = images[currentImageIndex];
            const hasMultipleImages = images.length > 1;
            const lastIndex = images.length - 1;
            return `
                <div class="modal-image-box board-gallery">
                    ${hasMultipleImages ? `<button type="button" id="modalImageLeftBtn" class="modal-image-arrow left ${currentImageIndex === 0 ? 'is-disabled' : ''}" onclick="modalImageLeft(event)" aria-label="이전 이미지">‹</button>` : ''}
                    <img class="board-gallery-image" id="modalMainImage" src="${currentImage.imgSrc}" alt="board image" ondblclick="fnOnlyLike(${boardId})">
                    ${hasMultipleImages ? `<button type="button" id="modalImageRightBtn" class="modal-image-arrow right ${currentImageIndex === lastIndex ? 'is-disabled' : ''}" onclick="modalImageRight(event)" aria-label="다음 이미지">›</button>` : ''}
                    ${hasMultipleImages ? `<span id="modalImageCounter" class="modal-image-counter">${currentImageIndex + 1} / ${images.length}</span>` : ''}
                </div>
            `;
        }

        function modalImageLeft(event, skipAnimation) {
            moveModalImage(event, -1, skipAnimation);
        }

        function modalImageRight(event, skipAnimation) {
            moveModalImage(event, 1, skipAnimation);
        }

        function moveModalImage(event, offset, skipAnimation) {
            event?.stopPropagation();
            if (!currentBoardData) return;
            const nextIndex = currentImageIndex + offset;
            if (nextIndex < 0 || nextIndex >= currentBoardData.img.length) return;

            const image = document.getElementById('modalMainImage');
            if (!skipAnimation && global.animateImageSwipe(image, offset < 0 ? 'previous' : 'next')) return;
            currentImageIndex = nextIndex;
            redrawModalImage();
        }

        function redrawModalImage() {
            const imageList = currentBoardData.img;

            const modalMainImage = document.getElementById('modalMainImage');
            const leftArrow = document.getElementById('modalImageLeftBtn');
            const rightArrow = document.getElementById('modalImageRightBtn');

            modalMainImage.src = imageList[currentImageIndex].imgSrc;
            global.preloadAdjacentImages(imageList, currentImageIndex);
            leftArrow.classList.toggle('is-disabled', currentImageIndex === 0);
            rightArrow.classList.toggle('is-disabled', currentImageIndex === imageList.length - 1);
            const imageCounter = document.getElementById('modalImageCounter');
            imageCounter.textContent = `${currentImageIndex + 1} / ${imageList.length}`;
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

        function fnLike(listId) {
            const like = document.getElementById('like' + listId);
            const likeCnt = document.getElementById('like_cnt' + listId);
            const liked = like.src.endsWith('ic_favorite.png');
            const url = liked ? `/api/favorite/delete?id=${listId}` : `/api/favorite/like?id=${listId}`;
            const method = liked ? 'DELETE' : 'POST';

            fetch(url, {
                method: method,
                headers: {
                    "Content-Type": "application/json; charset=utf-8",
                },
                credentials: "include",
            })
            .then((response) => response.json())
            .then((json) => {
                if (json['result'] > 0) {
                    likeCnt.innerText = String(parseInt(likeCnt.innerText, 10) + (liked ? -1 : 1));
                    like.src = liked ? "/img/ic_favorite_border.png" : "/img/ic_favorite.png";
                } else {
                    alert("다시 시도하여주십시오");
                }
            })
            .catch(() => {
                alert("다시 시도하여주십시오.");
            });
        }

        function fnOnlyLike(listId) {
            const like = document.getElementById('like' + listId);
            if (like.src.endsWith('ic_favorite.png')) return;
            fnLike(listId);
        }

        function fnHref(listId) {
            global.openFavoriteModal(listId);
        }

        function fnComment(listId) {
            global.openCommentModal(listId);
        }

        function fnProfile(email) {
            window.location.href = "/member/search/detail?email=" + email;
        }

        function fnEditModal() {
            const edit = modalBody.querySelector('.editDiv span');
            const complete = document.getElementById('modalComplete');
            const del = document.getElementById('modalDelete');
            const content = document.getElementById('modalContent');
            const editContent = document.getElementById('modalEditContent');
            const visibilityEditButton = document.getElementById('modalVisibilityEditButton');
            const visibilityEditPanel = document.getElementById('modalVisibilityEditPanel');
            const visibilitySaveButton = document.getElementById('modalVisibilitySaveButton');
            const visibilityCancelButton = document.getElementById('modalVisibilityCancelButton');

            edit.style.display = 'none';
            del.style.display = 'none';
            content.closest('.board-content').classList.add('is-hidden');
            complete.style.display = 'inline';
            editContent.style.display = 'inline';
            visibilityEditButton.style.display = 'none';
            visibilityEditPanel.classList.remove('is-hidden');
            visibilitySaveButton.style.display = 'none';
            visibilityCancelButton.style.display = 'none';
        }

        function fnEditCompleteModal(boardId) {
            const editContent = document.getElementById('modalEditContent');
            const editVisibility = document.getElementById('modalEditVisibility');
            fnUpdateBoardModal(boardId, editContent.value, editVisibility.value);
        }

        function fnModalVisibilityEdit() {
            const visibilityEditButton = document.getElementById('modalVisibilityEditButton');
            const visibilityEditPanel = document.getElementById('modalVisibilityEditPanel');
            visibilityEditButton.style.display = 'none';
            visibilityEditPanel.classList.remove('is-hidden');
        }

        function fnModalVisibilityCancel() {
            const visibilityEditButton = document.getElementById('modalVisibilityEditButton');
            const visibilityEditPanel = document.getElementById('modalVisibilityEditPanel');
            visibilityEditPanel.classList.add('is-hidden');
            visibilityEditButton.style.display = 'inline-block';
        }

        function fnSaveModalVisibility(boardId) {
            const content = document.getElementById('modalContent');
            const editVisibility = document.getElementById('modalEditVisibility');
            fnUpdateBoardModal(boardId, content.textContent, editVisibility.value);
        }

        function fnUpdateBoardModal(boardId, content, visibility) {
            fetch(`/api/board/view`, {
                method: 'PATCH',
                headers: {
                    "Content-Type": "application/json; charset=utf-8",
                },
                body: JSON.stringify({
                    id: boardId,
                    content: content,
                    visibility: visibility
                }),
                credentials: "include",
            })
            .then((response) => response.json())
            .then((json) => {
                if (json.result == -1) alert("부적절한 내용 감지되었습니다");
                else if (json.result == -3) {
                    alert("금칙어를 사용하여 계정이 정지되었습니다");
                    window.location.reload();
                } else if (json.result == -10) {
                    alert("다시 시도하여주십시오");
                } else if (currentBoardData?.id === boardId) {
                    showBoardModal(boardId);
                }
            })
            .catch(() => {
                alert("다시 시도하여주십시오");
            });
        }

        async function fnDeleteModal(boardId) {
            try {
                const response = await fetch(`/api/board/view/delete?id=${boardId}`, {
                    method: 'DELETE',
                    credentials: 'include',
                });
                const result = response.ok ? await response.json() : null;
                if (result?.result !== 1) {
                    alert("다시 시도하여주십시오");
                    return;
                }

                alert("삭제가 완료되었습니다");
                closeBoardModal(true);
                // A reload would otherwise restore the deleted post from this entry.
                history.replaceState(null, '', basePageUrl);
                window.location.reload();
            } catch (error) {
                alert("다시 시도하여주십시오");
            }
        }

        function escapeHtml(str) {
            return String(str)
                .replaceAll('&', '&amp;')
                .replaceAll('<', '&lt;')
                .replaceAll('>', '&gt;')
                .replaceAll('"', '&quot;')
                .replaceAll("'", '&#39;');
        }

        global.openBoardModal = openBoardModal;
        global.closeBoardModal = closeBoardModal;
        global.modalImageLeft = modalImageLeft;
        global.modalImageRight = modalImageRight;
        global.fnLike = fnLike;
        global.fnOnlyLike = fnOnlyLike;
        global.fnHref = fnHref;
        global.fnComment = fnComment;
        global.fnProfile = fnProfile;
        global.fnEditModal = fnEditModal;
        global.fnEditCompleteModal = fnEditCompleteModal;
        global.fnModalVisibilityEdit = fnModalVisibilityEdit;
        global.fnModalVisibilityCancel = fnModalVisibilityCancel;
        global.fnSaveModalVisibility = fnSaveModalVisibility;
        global.fnDeleteModal = fnDeleteModal;

        window.addEventListener('popstate', event => restoreBoardModal(event.state));
        restoreBoardModal(history.state);
    }

    global.initMemberBoardModal = initMemberBoardModal;
})(window);
