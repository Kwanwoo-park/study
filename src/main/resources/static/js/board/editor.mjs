// Both the detail page and the profile modal use the same controls and HTTP contract.
export function createBoardEditor({prefix = '', afterUpdate, afterDelete}, env = window) {
    const {document, StudyClient, StudyUI, ImageUpload, URL} = env;
    function field(name) {
        const id = prefix ? prefix + name[0].toUpperCase() + name.slice(1) : name;
        return document.getElementById(id);
    }

    function edit() {
        field('content').closest('.board-content').classList.add('is-hidden');
        for (const name of ['edit', 'delete', 'addPhotos', 'visibilitySaveButton', 'visibilityCancelButton']) {
            field(name).style.display = 'none';
        }
        field('complete').style.display = 'inline';
        const input = field('editContent');
        input.style.display = 'inline';
        input.maxLength = 8000;
        if (env.StudyBlocks && !input.dataset.blocks) {
            input.dataset.blocks = 'true';
            input.before(env.StudyBlocks.tools(input, 'post'));
        }
    }

    function cancelVisibility() {
        const control = field('editVisibility');
        control.checked = control.defaultChecked;
    }

    async function save(id, content) {
        const visibility = field('editVisibility').checked ? 'PUBLIC' : 'PRIVATE';
        try {
            const response = await StudyClient.request('/api/board/view', {
                method: 'PATCH',
                credentials: 'include',
                jsonBody: {id, content, visibility},
            });
            const {result} = await response.json();
            if (Number(result) === -1) {
                env.alert('부적절한 내용 감지되었습니다');
            } else if (Number(result) === -3) {
                env.alert('금칙어를 사용하여 계정이 정지되었습니다');
                env.location.reload();
            } else if (!response.ok || Number(result) === -10) {
                env.alert('다시 시도하여주십시오');
            } else {
                afterUpdate(id);
            }
        } catch {
            env.alert('다시 시도하여주십시오');
        }
    }

    function addPhotos(id) {
        const button = field('addPhotos');
        const dialog = StudyUI.clone('board-photo-picker');
        const picker = dialog.querySelector('input');
        const list = dialog.querySelector('.board-photo-list');
        const pick = dialog.querySelector('[data-pick]');
        const cancel = dialog.querySelector('[data-cancel]');
        const upload = dialog.querySelector('[data-upload]');
        const status = dialog.querySelector('[role="status"]');
        const selected = new Map();
        let busy = false;

        function update(pending = false) {
            busy = pending;
            list.inert = pending;
            pick.disabled = pending || selected.size >= 10;
            pick.textContent = selected.size ? '더 선택' : '파일 선택';
            cancel.disabled = pending;
            upload.disabled = pending || !selected.size;
            upload.textContent = selected.size + '개 추가';
        }

        function preview(file) {
            const movie = StudyUI.isVideoSource(file.name);
            const media = movie ? StudyUI.videoPlayer(file.name, 'metadata') : document.createElement('img');
            const url = URL.createObjectURL(file);
            if (!movie) media.alt = file.name;
            media.src = url;
            selected.set(file, () => {
                if (movie) StudyUI.releaseVideo(media);
                URL.revokeObjectURL(url);
            });
            const remove = document.createElement('button');
            remove.type = 'button';
            remove.className = 'btn btn-outline-danger btn-sm';
            remove.textContent = '제외';
            remove.setAttribute('aria-label', file.name + ' 제외');
            const item = document.createElement('div');
            item.append(media, remove);
            list.append(item);
            remove.onclick = () => {
                if (busy) return;
                selected.get(file)();
                selected.delete(file);
                item.remove();
                status.textContent = '';
                update();
                pick.focus();
            };
        }

        pick.onclick = () => picker.click();
        picker.onchange = async () => {
            const files = Array.from(picker.files);
            picker.value = '';
            if (busy || !files.length || !dialog.open) return;
            update(true);
            status.textContent = '첨부 파일을 준비하고 있습니다.';
            try {
                const snapshots = await ImageUpload.boardFiles(files, selected.keys());
                if (dialog.open) snapshots.forEach(preview);
                status.textContent = '';
            } catch (error) {
                status.textContent = error.message;
            } finally {
                update();
            }
        };
        upload.onclick = async () => {
            if (busy || !selected.size || !dialog.open) return;
            if (!button.isConnected) return dialog.close();
            update(true);
            status.textContent = '파일을 추가하고 있습니다.';
            try {
                const response = await StudyClient.request('/api/boardImg/save?id=' + encodeURIComponent(id), {
                    method: 'POST', credentials: 'include', body: ImageUpload.buildFormData(selected.keys()),
                });
                if (response.status === 413) {
                    status.textContent = '서버의 업로드 용량 제한을 초과했어요. 파일 크기를 줄여 주세요.';
                    return;
                }
                const data = await response.json();
                if (!response.ok || !(data.result > 0)) {
                    status.textContent = data.message || '파일을 추가하지 못했습니다.';
                    return;
                }
                dialog.close();
                if (button.isConnected) afterUpdate(id);
            } catch {
                status.textContent = '파일을 추가하지 못했습니다. 파일과 연결 상태를 확인해 주세요.';
            } finally {
                update();
            }
        };

        const close = () => dialog.close();
        cancel.onclick = close;
        dialog.oncancel = event => { if (busy) event.preventDefault(); };
        dialog.onclose = () => {
            env.removeEventListener('popstate', close);
            env.removeEventListener('pagehide', close);
            for (const release of selected.values()) release();
            selected.clear();
            dialog.remove();
        };
        env.addEventListener('popstate', close);
        env.addEventListener('pagehide', close);
        document.body.append(dialog);
        dialog.showModal();
        picker.click();
    }

    async function remove(id) {
        const permanent = field('delete').dataset.permanent === 'true';
        if (!env.confirm(permanent ? '다른 회원의 게시글을 영구 삭제할까요? 복원할 수 없습니다.' : '게시글을 휴지통으로 옮길까요?')) return;
        try {
            const response = await StudyClient.request('/api/board/view/delete?id=' + encodeURIComponent(id), {
                method: 'DELETE',
                credentials: 'include',
            });
            const data = response.ok ? await response.json() : null;
            if (data?.result !== 1) {
                env.alert('다시 시도하여주십시오');
                return;
            }
            env.alert('삭제가 완료되었습니다');
            afterDelete(data);
        } catch {
            env.alert('다시 시도하여주십시오');
        }
    }

    const saveContent = id => save(id, field('editContent').value);
    const saveVisibility = id => save(id, field('content').dataset?.blockSource ?? field('content').textContent);

    function bind(id) {
        field('addPhotos').onclick = () => addPhotos(id);
        field('edit').onclick = edit;
        field('complete').onclick = () => saveContent(id);
        field('delete').onclick = () => remove(id);
        field('visibilitySaveButton').onclick = () => saveVisibility(id);
        field('visibilityCancelButton').onclick = cancelVisibility;
    }

    return {bind, edit, remove, addPhotos, cancelVisibility, saveContent, saveVisibility};
}
