(function (global) {
    const PAGE_SIZE = 10;

    function createCommentPanel({list, input, submit, cancel, scrollArea = list, standalone = false, onCount}) {
        let view;
        let replyTo;
        let saving = false;

        scrollArea.addEventListener('scroll', () => {
            if (scrollArea.scrollTop + scrollArea.clientHeight >= scrollArea.scrollHeight - 10) loadComments();
        });
        cancel.addEventListener('click', () => {
            replyTo = null;
            cancel.classList.add('is-hidden');
            input.focus();
        });
        submit.addEventListener('click', submitComment);
        input.addEventListener('keydown', event => {
            if (event.key !== 'Enter' || event.shiftKey || event.isComposing) return;
            event.preventDefault();
            submit.click();
        });
        list.addEventListener('click', event => {
            const action = event.target.closest('[data-comment-action]');
            if (!action) return;
            const row = action.closest('[data-comment-id]');
            const id = Number(row.dataset.commentId);

            switch (action.dataset.commentAction) {
                case 'reply':
                    replyTo = id;
                    cancel.textContent = row.querySelector('.comment-modal-profile-link').textContent.trim() + '님에게 답글 쓰기 · 취소';
                    cancel.classList.remove('is-hidden');
                    input.focus();
                    break;
                case 'replies':
                    toggleReplies(row);
                    break;
                case 'edit':
                    editComment(row, id);
                    break;
                case 'delete':
                    if (confirm('댓글과 그 답글을 삭제할까요?')) {
                        save(`/api/comment/delete?id=${view.boardId}`, 'DELETE', {id}, refresh);
                    }
                    break;
                case 'edit-reply':
                case 'cancel-edit':
                case 'delete-reply':
                    changeReply(row, action.closest('[data-reply-id]'), action.dataset.commentAction);
                    break;
            }
        });

        function open(boardId, returnUrl = '', target) {
            resetComposer();
            return refresh(boardId, returnUrl, target);
        }

        function close() {
            view = null;
            list.replaceChildren();
            resetComposer();
        }

        function refresh(boardId = view.boardId, returnUrl = view.returnUrl, target) {
            view = {boardId, returnUrl, nextCursor: 1, loading: false};
            list.replaceChildren();
            return loadComments(target);
        }

        async function loadComments(target) {
            const current = view;
            if (!current || current.loading || !current.nextCursor) return;

            current.loading = true;
            try {
                const data = await pageFor('comment', current.boardId, current.nextCursor, target?.comment);
                if (current !== view) return;
                if (data.earlierPages) {
                    const first = document.createElement('li');
                    first.append(moreButton('최신 댓글부터 보기', () => refresh()));
                    list.append(first);
                }
                current.nextCursor = data.nextCursor;
                renderComments(data, current.returnUrl);
                onCount?.(current.boardId, data.totalCount);
                if (standalone) window.fnNotificationArrived?.();
                if (data.missing) return missingTarget(list, '댓글');
                if (target?.comment) {
                    const row = list.querySelector(`[data-comment-id="${target.comment}"]`);
                    if (target.reply) await showReplies(row, target.reply);
                    else highlight(row);
                }
            } catch (error) {
                if (current === view) showError(error);
            } finally {
                current.loading = false;
            }
        }

        function missingTarget(container, type) {
            const notice = document.createElement(container === list ? 'li' : 'div');
            notice.className = 'comment-modal-item';
            notice.setAttribute('role', 'status');
            notice.textContent = '삭제된 ' + type + '입니다.';
            container.prepend(notice);
            if (container !== list) highlight(notice);
        }

        function highlight(row) {
            row.classList.add('discussion-target');
            row.tabIndex = -1;
            row.focus({preventScroll: true});
            row.scrollIntoView({block: 'center'});
        }

        function renderComments(data, returnUrl) {
            list.querySelector('#commentLoadMore')?.remove();

            if (list.children.length === 0 && data.list.length === 0) {
                const empty = document.createElement('li');
                empty.className = 'comment-modal-item';
                empty.textContent = '등록된 댓글이 없습니다';
                list.append(empty);
            }

            for (const item of data.list) {
                const row = document.createElement('li');
                row.className = 'comment-modal-item';
                row.dataset.commentId = item.id;
                row.innerHTML = commentMarkup(item, data, returnUrl);
                list.append(row);
            }

            if (standalone && data.nextCursor) {
                const more = document.createElement('li');
                more.id = 'commentLoadMore';
                more.className = 'comment-modal-item';
                more.append(moreButton('댓글 더 보기', loadComments));
                list.append(more);
            }
        }

        function submitComment() {
            if (!view || !input.value.trim()) return;
            const commentId = replyTo;

            if (!commentId) {
                return save('/api/comment', 'POST', {id: view.boardId, comments: input.value}, () => {
                    resetComposer();
                    return refresh();
                });
            }

            return save('/api/reply', 'POST', {id: commentId, reply: input.value}, () => {
                resetComposer();
                const row = list.querySelector(`[data-comment-id="${commentId}"]`);
                if (standalone && row) return showReplies(row);
                return refresh();
            });
        }

        function resetComposer() {
            replyTo = null;
            input.value = '';
            cancel.classList.add('is-hidden');
        }

        function editComment(row, id) {
            const editor = row.querySelector('.comment-modal-edit');
            const text = row.querySelector('.comment-modal-text');
            if (editor.classList.contains('is-hidden')) {
                editor.classList.remove('is-hidden');
                text.classList.add('is-hidden');
                editor.focus();
                return;
            }
            return save('/api/comment/update', 'PATCH', {id, comments: editor.value}, refresh);
        }

        async function save(url, method, body, onSaved) {
            if (saving) return;
            const current = view;
            saving = true;
            submit.disabled = true;
            try {
                const data = await request(url, method, body);
                if (current === view && data) await onSaved();
            } catch (error) {
                if (current === view) showError(error);
            } finally {
                saving = false;
                submit.disabled = false;
            }
        }

        function toggleReplies(row) {
            const area = row.querySelector('.comment-modal-reply-list');
            if (area) {
                area.remove();
                setRepliesExpanded(row, false);
            } else {
                return showReplies(row);
            }
        }

        function changeReply(parent, row, action) {
            const id = row.dataset.replyId;
            if (action === 'delete-reply') {
                if (confirm('답글을 삭제할까요?')) save('/api/reply/' + id, 'DELETE', null, () => showReplies(parent));
                return;
            }
            const editor = row.querySelector('textarea');
            const text = row.querySelector('.comment-modal-reply-text');
            const button = row.querySelector('[data-comment-action="edit-reply"]');
            const cancelEdit = row.querySelector('[data-comment-action="cancel-edit"]');
            function finish() {
                editor.hidden = cancelEdit.hidden = true;
                text.hidden = false;
                button.textContent = '수정';
            }
            if (action === 'cancel-edit') {
                editor.value = editor.defaultValue;
                finish();
            } else if (editor.hidden) {
                editor.hidden = cancelEdit.hidden = false;
                text.hidden = true;
                button.textContent = '저장';
                editor.focus();
            } else if (editor.value.trim()) {
                const reply = editor.value;
                save('/api/reply/' + id, 'PATCH', {reply}, () => {
                    text.querySelector('span').textContent = reply;
                    editor.defaultValue = reply;
                    if (editor.value === reply) finish();
                });
            } else editor.focus();
        }

        function showReplies(row, target) {
            row.querySelector('.comment-modal-reply-list')?.remove();
            const area = document.createElement('div');
            area.className = 'comment-modal-reply-list';
            row.append(area);
            setRepliesExpanded(row, true);
            return loadReplies(area, row.dataset.commentId, 1, null, target);
        }

        function setRepliesExpanded(row, expanded) {
            const toggle = row.querySelector('[data-comment-action="replies"]');
            if (!toggle) return;
            toggle.setAttribute('aria-expanded', String(expanded));
            toggle.textContent = `답글 ${toggle.dataset.count}개 ${expanded ? '숨기기' : '모두 보기'}`;
        }

        async function loadReplies(area, id, cursor, button, target) {
            if (button) button.disabled = true;
            try {
                const data = await pageFor('reply', id, cursor, target);
                if (!list.contains(area)) return;
                const parent = area.closest('[data-comment-id]');
                let toggle = parent.querySelector('[data-comment-action="replies"]');
                if (!data.totalCount) {
                    toggle?.remove();
                    if (data.missing) missingTarget(area, '답글');
                    else area.remove();
                    return;
                }
                if (!toggle) {
                    toggle = document.createElement('button');
                    toggle.type = 'button';
                    toggle.className = 'comment-text-button';
                    toggle.dataset.commentAction = 'replies';
                    parent.querySelector('.comment-modal-reply-row').append(toggle);
                }
                toggle.dataset.count = data.totalCount;
                setRepliesExpanded(parent, true);
                if (data.earlierPages) area.append(moreButton('처음 답글부터 보기', () => showReplies(parent)));
                button?.remove();
                for (const item of data.list) {
                    const row = document.createElement('div');
                    row.className = 'comment-modal-reply-item';
                    row.dataset.replyId = item.id;
                    row.innerHTML = replyMarkup(item, data);
                    area.append(row);
                }
                if (data.missing) missingTarget(area, '답글');
                else if (target) highlight(area.querySelector(`[data-reply-id="${target}"]`));
                if (data.nextCursor) {
                    area.append(moreButton('답글 더 보기', next => loadReplies(area, id, data.nextCursor, next)));
                }
            } catch (error) {
                if (!list.contains(area)) return;
                if (button) button.disabled = false;
                showError(error);
            }
        }

        return {open, close};
    }

    // Comments use descending IDs and replies use ascending IDs. Locate old alerts without loading every page.
    async function pageFor(type, id, cursor, target) {
        const first = await request(listUrl(type, id, cursor));
        if (!target || first.list.some(item => item.id === target)) return first;
        let low = 2, high = Math.ceil(first.totalCount / PAGE_SIZE);
        while (low <= high) {
            const mid = Math.floor((low + high) / 2);
            const data = await request(listUrl(type, id, mid));
            if (data.list.some(item => item.id === target)) return {...data, earlierPages: true};
            if (!data.list.length || (type === 'comment' ? target > data.list[0].id : target < data.list[0].id)) high = mid - 1;
            else low = mid + 1;
        }
        return {...first, missing: true};
    }

    function listUrl(type, id, cursor) {
        return `/api/${type}/list?id=${encodeURIComponent(id)}&cursor=${cursor - 1}&limit=${PAGE_SIZE}`;
    }

    async function request(url, method = 'GET', body) {
        const options = {method, credentials: 'include'};
        if (body) {
            options.headers = {'Content-Type': 'application/json; charset=utf-8'};
            options.body = JSON.stringify(body);
        }
        const response = await fetch(url, options);
        const data = await response.json();

        if (method === 'POST' || method === 'PATCH') {
            if (data.result === -3) {
                alert('금칙어를 사용하여 계정이 정지되었습니다');
                window.location.reload();
                return null;
            }
            if (data.result === -1 || data.result === -2) {
                alert('부적절한 내용이 감지되었습니다');
                return null;
            }
        }
        if (!response.ok || !(data.result > 0)) throw new Error('댓글 또는 답글 요청 실패');
        return data;
    }

    function showError(error) {
        console.error(error);
        alert('다시 시도해 주세요');
    }

    function moreButton(text, load) {
        const button = document.createElement('button');
        button.type = 'button';
        button.className = 'btn btn-light btn-sm';
        button.textContent = text;
        button.addEventListener('click', () => load(button));
        return button;
    }

    function profileLink(member, prefix = '') {
        return `<a class="comment-modal-profile-link" href="/member/search/detail?email=${encodeURIComponent(member.email)}">${prefix}${escapeHtml(member.name)}</a>`;
    }

    function profileImage(member) {
        return `<img src="${escapeHtml(member.profile)}" class="comment-modal-profile-img" alt="프로필">`;
    }

    function commentMarkup(item, data, returnUrl) {
        let reportUrl = `/report?targetType=COMMENT&targetId=${encodeURIComponent(item.id)}`;
        if (returnUrl) reportUrl += `&amp;returnUrl=${encodeURIComponent(returnUrl)}`;
        const own = item.member.email === data.member;
        let actions = own || data.isAdmin === true
            ? `<button type="button" class="comment-text-button" data-comment-action="edit">수정</button>
               <button type="button" class="comment-text-button" data-comment-action="delete">삭제</button>`
            : '';
        if (!own) actions += `<a class="comment-modal-report-link" href="${reportUrl}">신고</a>`;

        return `
            <div class="comment-modal-profile-row">
                ${profileImage(item.member)}
                ${profileLink(item.member)}
                <div class="comment-modal-actions">${actions}</div>
            </div>
            <pre class="comment-modal-text">${escapeHtml(item.comments)}</pre>
            <textarea class="form-control comment-modal-edit is-hidden" rows="4" aria-label="댓글 수정">${escapeHtml(item.comments)}</textarea>
            <div class="comment-modal-reply-row">
                <button type="button" class="comment-text-button" data-comment-action="reply">답글 달기</button>
                ${item.replyCount > 0 ? `<button type="button" class="comment-text-button" data-comment-action="replies" data-count="${item.replyCount}" aria-expanded="false">답글 ${item.replyCount}개 모두 보기</button>` : ''}
            </div>`;
    }

    function replyMarkup(item, data) {
        const actions = item.member.email === data.member || data.isAdmin === true
            ? `<div class="comment-modal-actions">
                <button type="button" class="comment-text-button" data-comment-action="edit-reply">수정</button>
                <button type="button" class="comment-text-button" data-comment-action="cancel-edit" hidden>취소</button>
                <button type="button" class="comment-text-button" data-comment-action="delete-reply">삭제</button>
               </div>
               <textarea class="form-control" aria-label="답글 수정" hidden>${escapeHtml(item.reply)}</textarea>` : '';
        return `
            ${profileImage(item.member)}
            <div class="comment-modal-reply-content">
                ${profileLink(item.member)}
                <pre class="comment-modal-reply-text">${profileLink(item.commentMember, '@')} <span>${escapeHtml(item.reply)}</span></pre>
                ${actions}
            </div>`;
    }

    global.createCommentPanel = createCommentPanel;
})(window);
