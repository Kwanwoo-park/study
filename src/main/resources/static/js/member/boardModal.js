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
            if (board.locked) {
                const author = document.createElement('strong');
                author.className = 'modal-profile';
                author.textContent = board.member.name;
                modalBody.replaceChildren(author, global.paidBoardPreview(board));
                return;
            }
            const registeredAt = new Date(board.registerTime);
            const createdDate = `${registeredAt.getFullYear()}년 ${registeredAt.getMonth() + 1}월 ${registeredAt.getDate()}일`;
            const imageList = board.img;
            const owner = board.member.email === data.email;
            const canEdit = owner || data.isAdmin === true;
            const liked = data.like;
            const saved = data.bookmarked === true;
            const hasMultipleImages = imageList.length > 1;
            global.preloadAdjacentImages(imageList, currentImageIndex);

            modalBody.innerHTML = `
                <div class="modal-profile" data-email="${escapeHtml(board.member.email)}" onclick="fnProfile(this.dataset.email)">
                    <img class="modal-profile-img" src="${board.member.profile}">
                    <span>${escapeHtml(board.member.name)}</span>
                </div>

                ${canEdit ? renderBoardEditor(board, owner) : ''}
                ${imageList.length ? renderBoardGallery(board.id, imageList) : ''}

                <div class="modal-info">
                    <div class="icon-box">
                        <span id="modalReaction"></span>
                        <img id="comment${board.id}" src="/img/ic_chat_black.png" class="icon" onclick="fnComment(${board.id})">
                        <button type="button" class="board-bookmark-icon" data-board-bookmark="${board.id}"
                                data-saved="${saved}" aria-label="나만 저장" aria-pressed="${saved}"
                                title="${saved ? '저장 취소' : '나만 저장'}"></button>
                        <a class="board-task-icon" href="/todo?boardId=${board.id}"
                           aria-label="할 일로 저장" title="할 일로 저장"></a>
                        <button type="button" class="board-share-icon" data-board-share="${board.id}"
                                aria-haspopup="dialog" aria-label="채팅으로 공유" title="채팅으로 공유"></button>
                        ${!owner ? `<a class="btn btn-outline-danger btn-sm report-button" href="/report?targetType=BOARD&targetId=${encodeURIComponent(board.id)}&returnUrl=${encodeURIComponent(basePageUrl)}">신고</a>` : ''}
                    </div>

                    ${!owner && board.member.acceptsSupport && board.member.id
                        ? `<a class="btn btn-outline-primary btn-sm" href="/account/payments?support=${encodeURIComponent(board.member.id)}&amp;board=${encodeURIComponent(board.id)}">작성자 후원하기</a>` : ''}
                    <div class="like" onclick="fnHref(${board.id})">
                        <label class="form-label">반응</label>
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

            document.getElementById('modalReaction').replaceWith(
                boardReactionControl(board.id, data.reaction || (liked ? '❤️' : ''), !owner && board.member.id));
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

        function renderBoardEditor(board, owner) {
            const isPrivate = board.visibility === 'PRIVATE';
            return `
                <div class="editDiv">
                    <button type="button" class="btn btn-outline-primary btn-sm" id="modalAddPhotos" onclick="fnAddPhotosModal(${board.id})">사진 추가</button>
                    <button type="button" class="btn btn-outline-secondary btn-sm" id="modalEdit" onclick="fnEditModal()">수정</button>
                    <button type="button" class="btn btn-primary btn-sm" onclick="fnEditCompleteModal(${board.id})" id="modalComplete" style="display: none;">저장</button>
                    <button type="button" class="btn btn-outline-danger btn-sm" onclick="fnDeleteModal(${board.id})" id="modalDelete" data-permanent="${!owner}">삭제</button>
                    <div class="visibility-editor">
                        <label class="visibility-switch"><span>공개 설정</span>
                            <input type="checkbox" role="switch" class="form-switch-control" aria-label="전체 공개"
                                   id="modalEditVisibility" ${isPrivate ? '' : 'checked'}>
                            <span class="visibility-on" aria-hidden="true">공개</span>
                            <span class="visibility-off" aria-hidden="true">비공개</span>
                        </label>
                        <div class="visibility-actions">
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

        const editor = createBoardEditor({
            prefix: 'modal',
            afterUpdate(boardId) {
                if (currentBoardData?.id === boardId) showBoardModal(boardId);
            },
            afterDelete() {
                closeBoardModal(true);
                // Reload the profile without restoring the deleted post from this entry.
                history.replaceState(null, '', basePageUrl);
                window.location.reload();
            },
        });

        global.openBoardModal = openBoardModal;
        global.closeBoardModal = closeBoardModal;
        global.modalImageLeft = modalImageLeft;
        global.modalImageRight = modalImageRight;
        global.fnEditModal = editor.edit;
        global.fnEditCompleteModal = editor.saveContent;
        global.fnModalVisibilityCancel = editor.cancelVisibility;
        global.fnSaveModalVisibility = editor.saveVisibility;
        global.fnAddPhotosModal = editor.addPhotos;
        global.fnDeleteModal = editor.remove;

        window.addEventListener('popstate', event => restoreBoardModal(event.state));
        restoreBoardModal(history.state);
    }

    global.initMemberBoardModal = initMemberBoardModal;
})(window);
