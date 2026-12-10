initBoardContent(document.getElementById('content'));
initCommentModal();
initFavoriteModal();

function fnEdit() {
    const edit = document.getElementById('edit');
    const complete = document.getElementById('complete');
    const del = document.getElementById('delete');
    const content = document.getElementById('content');
    const editContent = document.getElementById('editContent');
    const visibilitySaveButton = document.getElementById('visibilitySaveButton');
    const visibilityCancelButton = document.getElementById('visibilityCancelButton');

    edit.style.display = 'none';
    del.style.display = 'none';
    content.closest('.board-content').classList.add('is-hidden');

    complete.style.display = 'inline';
    editContent.style.display = 'inline';
    visibilitySaveButton.style.display = 'none';
    visibilityCancelButton.style.display = 'none';
}

function fnEditComplete(boardId) {
    const editContent = document.getElementById('editContent');
    const editVisibility = document.getElementById('editVisibility');

    fnUpdateBoard(boardId, editContent.value, editVisibility.checked ? 'PUBLIC' : 'PRIVATE');
}

function fnVisibilityCancel() {
    const control = document.getElementById('editVisibility');
    control.checked = control.defaultChecked;
}

function fnVisibilityComplete(boardId) {
    const content = document.getElementById('content');
    const editVisibility = document.getElementById('editVisibility');
    fnUpdateBoard(boardId, content.textContent, editVisibility.checked ? 'PUBLIC' : 'PRIVATE');
}

function fnUpdateBoard(boardId, content, visibility) {
    const data = {
        id: boardId,
        content: content,
        visibility: visibility
    };

    fetch(`/api/board/view`, {
        method: 'PATCH',
        headers: {
            "Content-Type": "application/json; charset=utf-8",
        },
        body: JSON.stringify(data),
        credentials: "include",
    })
    .then((response) => response.json())
    .then((json) => {
        if (json['result'] == -1)
            alert("부적절한 내용 감지되었습니다");
        else if (json['result'] == -3) {
            alert("금칙어를 사용하여 계정이 정지되었습니다");
            window.location.reload();
        } else if (json['result'] == -10)
            alert("다시 시도하여주십시오");
        else
            window.location.reload();
    })
    .catch((error) => {
        alert("다시 시도하여주십시오");
    })
}

async function fnDelete(boardId) {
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
        fnDetail(encodeURIComponent(result.email));
    } catch (error) {
        alert("다시 시도하여주십시오");
    }
}

function fnPrevious(previous) {
    window.location.href = `/board/view?id=` + previous
}

function fnNext(next) {
    window.location.href = `/board/view?id=` + next
}
