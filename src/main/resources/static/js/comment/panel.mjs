import {createCursorList} from '../core/cursor-list.mjs';

const PAGE_SIZE = 10;

export function createCommentPanel({list, input, submit, cancel, scrollArea = list, standalone = false, onCount}, env = window) {
    const {document, StudyClient, StudyUI} = env;
    let replyTo;
    let saving = false;
    const pages = createCursorList({
        list, scrollArea, label: '댓글',
        read({boardId, nextCursor, target}, signal) {
            return pageFor('comment', boardId, nextCursor, target?.comment, signal);
        },
        render(data, current) {
            if (data.earlierPages) {
                const first = document.createElement('li');
                first.append(moreButton('최신 댓글부터 보기', () => refresh()));
                list.append(first);
            }
            renderComments(data, current.returnUrl);
        },
        async after(data, current) {
            const {target} = current;
            current.target = null;
            onCount?.(current.boardId, data.totalCount);
            if (standalone) env.fnNotificationArrived?.();
            if (data.missing) return missingTarget(list, '댓글');
            if (!target?.comment) return;
            const row = list.querySelector(`[data-comment-id="${target.comment}"]`);
            if (target.reply) await showReplies(row, target.reply);
            else highlight(row);
        },
    }, env);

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
                if (env.confirm('댓글과 그 답글을 삭제할까요?')) {
                    save(`/api/comment/delete?id=${pages.current.boardId}`, 'DELETE', {id}, refresh);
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
        pages.close();
        resetComposer();
    }

    function refresh(boardId = pages.current.boardId, returnUrl = pages.current.returnUrl, target) {
        return pages.open({boardId, returnUrl, target});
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
        if (list.children.length === 0 && data.list.length === 0) {
            const empty = document.createElement('li');
            empty.className = 'comment-modal-item';
            empty.textContent = '등록된 댓글이 없습니다';
            list.append(empty);
        }

        for (const item of data.list) {
            const row = commentRow(item, data, returnUrl);
            setRepliesExpanded(row, false, item.replyCount);
            list.append(row);
        }
    }

    function submitComment() {
        if (!pages.current || !input.value.trim()) return;
        const commentId = replyTo;

        if (!commentId) {
            return save('/api/comment', 'POST', {id: pages.current.boardId, comments: input.value}, () => {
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
        const current = pages.current;
        saving = true;
        submit.disabled = true;
        try {
            const data = await write(url, method, body);
            if (current === pages.current && data) await onSaved();
        } catch (error) {
            if (current === pages.current) showError(error);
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
            if (env.confirm('답글을 삭제할까요?')) save('/api/reply/' + id, 'DELETE', null, () => showReplies(parent));
            return;
        }
        editReply(row, id, action === 'cancel-edit');
    }

    function editReply(row, id, cancel) {
        const editor = row.querySelector('textarea');
        const text = row.querySelector('.comment-modal-reply-text');
        const button = row.querySelector('[data-comment-action="edit-reply"]');
        const cancelEdit = row.querySelector('[data-comment-action="cancel-edit"]');
        function setEditing(active) {
            editor.hidden = cancelEdit.hidden = !active;
            text.hidden = active;
            button.textContent = active ? '저장' : '수정';
        }

        if (cancel) {
            editor.value = editor.defaultValue;
            return setEditing(false);
        }
        if (editor.hidden) {
            setEditing(true);
            return editor.focus();
        }
        const reply = editor.value;
        if (!reply.trim()) return editor.focus();
        save('/api/reply/' + id, 'PATCH', {reply}, () => {
            row.querySelector('[data-reply-text]').textContent = reply;
            editor.defaultValue = reply;
            if (editor.value === reply) setEditing(false);
        });
    }

    function showReplies(row, target) {
        row.querySelector('.comment-modal-reply-list')?.remove();
        const area = document.createElement('div');
        area.className = 'comment-modal-reply-list';
        row.append(area);
        setRepliesExpanded(row, true);
        return loadReplies(area, row.dataset.commentId, 1, null, target);
    }

    function setRepliesExpanded(row, expanded, count) {
        const toggle = row.querySelector('[data-comment-action="replies"]');
        if (count != null) toggle.dataset.count = count;
        toggle.hidden = !(Number(toggle.dataset.count) > 0);
        toggle.setAttribute('aria-expanded', String(expanded));
        toggle.textContent = toggle.hidden ? '' : `답글 ${toggle.dataset.count}개 ${expanded ? '숨기기' : '모두 보기'}`;
    }

    async function loadReplies(area, id, cursor, button, target) {
        if (button) button.disabled = true;
        try {
            const data = await pageFor('reply', id, cursor, target, pages.current.controller.signal);
            if (!list.contains(area)) return;
            renderReplies(area, id, data, button, target);
        } catch (error) {
            if (!list.contains(area)) return;
            console.error(error);
            if (button) {
                button.disabled = false;
                button.textContent = '답글 다시 불러오기';
            } else {
                area.replaceChildren(moreButton('답글 다시 불러오기', () => showReplies(area.closest('[data-comment-id]'), target)));
            }
        }
    }

    function renderReplies(area, id, data, button, target) {
        const parent = area.closest('[data-comment-id]');
        setRepliesExpanded(parent, data.totalCount > 0, data.totalCount);
        if (!data.totalCount) {
            if (data.missing) missingTarget(area, '답글');
            else area.remove();
            return;
        }
        if (data.earlierPages) area.append(moreButton('처음 답글부터 보기', () => showReplies(parent)));
        button?.remove();
        for (const item of data.list) area.append(replyRow(item, data));
        if (data.missing) missingTarget(area, '답글');
        else if (target) highlight(area.querySelector(`[data-reply-id="${target}"]`));
        if (data.nextCursor) {
            area.append(moreButton('답글 더 보기', next => loadReplies(area, id, data.nextCursor, next)));
        }
    }

    // Comments use descending IDs and replies use ascending IDs. Locate old alerts without loading every page.
    async function pageFor(type, id, cursor, target, signal) {
        const read = async page => {
            const data = await StudyClient.getJson(listUrl(type, id, page), {signal});
            if (!(data?.result > 0) || !Array.isArray(data.list)) throw new Error('댓글 또는 답글 조회 실패');
            return data;
        };
        const first = await read(cursor);
        if (!target || first.list.some(item => item.id === target)) return first;
        let low = 2, high = Math.ceil(first.totalCount / PAGE_SIZE);
        while (low <= high) {
            const mid = Math.floor((low + high) / 2);
            const data = await read(mid);
            if (data.list.some(item => item.id === target)) return {...data, earlierPages: true};
            const firstId = data.list[0]?.id;
            const beforePage = type === 'comment' ? target > firstId : target < firstId;
            if (!data.list.length || beforePage) high = mid - 1;
            else low = mid + 1;
        }
        return {...first, missing: true};
    }

    function listUrl(type, id, cursor) {
        return `/api/${type}/list?id=${encodeURIComponent(id)}&cursor=${cursor - 1}&limit=${PAGE_SIZE}`;
    }

    async function write(url, method, body) {
        const response = await StudyClient.request(url, {
            method, credentials: 'include', jsonBody: body ?? undefined,
        });
        const data = await response.json();

        if (method === 'POST' || method === 'PATCH') {
            if (data.result === -3) {
                env.alert('금칙어를 사용하여 계정이 정지되었습니다');
                env.location.reload();
                return null;
            }
            if (data.result === -1 || data.result === -2) {
                env.alert('부적절한 내용이 감지되었습니다');
                return null;
            }
        }
        if (!response.ok || !(data.result > 0)) throw new Error('댓글 또는 답글 요청 실패');
        return data;
    }

    function showError(error) {
        console.error(error);
        env.alert('다시 시도해 주세요');
    }

    function moreButton(text, load) {
        const button = document.createElement('button');
        button.type = 'button';
        button.className = 'btn btn-light btn-sm';
        button.textContent = text;
        button.addEventListener('click', () => load(button));
        return button;
    }

    function bindProfileLink(link, member, prefix = '') {
        link.textContent = prefix + (member?.name ?? '알 수 없는 회원');
        if (member?.email) link.href = '/member/search/detail?email=' + encodeURIComponent(member.email);
    }

    function bindAuthor(row, member, data) {
        const image = row.querySelector('.comment-modal-profile-img');
        if (member?.profile) image.src = member.profile;
        else image.remove();
        bindProfileLink(row.querySelector('.comment-modal-profile-link'), member);
        const own = member != null && member.email === data.member;
        return {own, editable: own || data.isAdmin === true};
    }

    function commentRow(item, data, returnUrl) {
        const row = StudyUI.clone('comment-row-template');
        row.dataset.commentId = item.id;
        const {own, editable} = bindAuthor(row, item.member, data);
        row.querySelector('.comment-modal-text').textContent = item.comments;

        const editor = row.querySelector('.comment-modal-edit');
        if (editable) {
            editor.defaultValue = item.comments;
        } else {
            editor.remove();
            row.querySelector('[data-comment-action="edit"]').remove();
            row.querySelector('[data-comment-action="delete"]').remove();
        }

        const report = row.querySelector('.comment-modal-report-link');
        if (own) report.remove();
        else {
            const query = new URLSearchParams({targetType: 'COMMENT', targetId: item.id});
            if (returnUrl) query.set('returnUrl', returnUrl);
            report.href = '/report?' + query;
        }
        return row;
    }

    function replyRow(item, data) {
        const row = StudyUI.clone('reply-row-template');
        row.dataset.replyId = item.id;
        const {editable} = bindAuthor(row, item.member, data);
        bindProfileLink(row.querySelector('[data-mention]'), item.commentMember, '@');
        row.querySelector('[data-reply-text]').textContent = item.reply;
        const editor = row.querySelector('textarea');
        if (editable) {
            editor.defaultValue = item.reply;
        } else {
            editor.remove();
            row.querySelector('.comment-modal-actions').remove();
        }
        return row;
    }

    return {open, close};
}
