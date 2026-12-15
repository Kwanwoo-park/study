initBoardContent(document.getElementById('content'));
initCommentModal();
initFavoriteModal();

const boardEditor = createBoardEditor({
    afterUpdate: () => window.location.reload(),
    afterDelete: data => fnDetail(encodeURIComponent(data.email)),
});

function fnDelete(boardId) {
    return boardEditor.remove(boardId);
}

function openAdjacentBoard(id) {
    window.location.href = '/board/view?id=' + encodeURIComponent(id);
}
