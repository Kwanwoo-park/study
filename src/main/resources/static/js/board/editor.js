// Both the detail page and the profile modal use the same controls and HTTP contract.
function createBoardEditor({prefix = '', afterUpdate, afterDelete}) {
    function field(name) {
        const id = prefix ? prefix + name[0].toUpperCase() + name.slice(1) : name;
        return document.getElementById(id);
    }

    function edit() {
        field('content').closest('.board-content').classList.add('is-hidden');
        for (const name of ['edit', 'delete', 'visibilitySaveButton', 'visibilityCancelButton']) {
            field(name).style.display = 'none';
        }
        field('complete').style.display = 'inline';
        const input = field('editContent');
        input.style.display = 'inline';
        input.maxLength = 8000;
        if (window.StudyBlocks && !input.dataset.blocks) {
            input.dataset.blocks = 'true';
            input.before(window.StudyBlocks.tools(input, 'post'));
        }
    }

    function cancelVisibility() {
        const control = field('editVisibility');
        control.checked = control.defaultChecked;
    }

    async function save(id, content) {
        const visibility = field('editVisibility').checked ? 'PUBLIC' : 'PRIVATE';
        try {
            const response = await fetch('/api/board/view', {
                method: 'PATCH',
                credentials: 'include',
                headers: {'Content-Type': 'application/json; charset=utf-8'},
                body: JSON.stringify({id, content, visibility}),
            });
            const {result} = await response.json();
            if (Number(result) === -1) {
                alert('부적절한 내용 감지되었습니다');
            } else if (Number(result) === -3) {
                alert('금칙어를 사용하여 계정이 정지되었습니다');
                window.location.reload();
            } else if (!response.ok || Number(result) === -10) {
                alert('다시 시도하여주십시오');
            } else {
                afterUpdate(id);
            }
        } catch {
            alert('다시 시도하여주십시오');
        }
    }

    async function remove(id) {
        try {
            const response = await fetch('/api/board/view/delete?id=' + encodeURIComponent(id), {
                method: 'DELETE',
                credentials: 'include',
            });
            const data = response.ok ? await response.json() : null;
            if (data?.result !== 1) {
                alert('다시 시도하여주십시오');
                return;
            }
            alert('삭제가 완료되었습니다');
            afterDelete(data);
        } catch {
            alert('다시 시도하여주십시오');
        }
    }

    return {
        edit, remove, cancelVisibility,
        saveContent: id => save(id, field('editContent').value),
        saveVisibility: id => save(id, field('content').dataset?.blockSource ?? field('content').textContent),
    };
}
