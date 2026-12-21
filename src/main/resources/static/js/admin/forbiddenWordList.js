const wordForm = document.getElementById('wordForm');
const showWordForm = document.getElementById('showWordForm');
const selectionCount = document.getElementById('forbidden-selection-count');
const checkboxes = [...document.querySelectorAll('.admin-forbidden-checkbox')];
const changes = document.querySelectorAll('.admin-forbidden-actions button');

showWordForm.addEventListener('click', () => {
    wordForm.hidden = !wordForm.hidden;
    showWordForm.setAttribute('aria-expanded', String(!wordForm.hidden));
    if (!wordForm.hidden) wordForm.elements.word.focus();
});

wordForm.addEventListener('submit', event => {
    event.preventDefault();
    saveWords('save', 'POST', {word: wordForm.elements.word.value.trim(), risk: wordForm.elements.risk.value});
});

function selectedIds() {
    return checkboxes.filter(box => box.checked).map(box => Number(box.value));
}

checkboxes.forEach(box => box.addEventListener('change', () => {
    const count = selectedIds().length;
    changes.forEach(button => button.disabled = count === 0);
    selectionCount.textContent = count ? count + '개 항목 선택됨' : '이전 신청 중 처리할 항목을 선택하세요.';
    selectionCount.classList.toggle('has-selection', count > 0);
}));

changes.forEach(button => button.addEventListener('click', () => {
    const status = button.id === 'changeExamine' ? 'examine' : 'approval';
    saveWords('change/' + status, 'PATCH', {idList: selectedIds()});
}));

async function saveWords(path, method, body) {
    try {
        const response = await fetch('/api/admin/forbidden/word/' + path, {
            method,
            headers: {'Content-Type': 'application/json; charset=utf-8'},
            credentials: 'include',
            body: JSON.stringify(body)
        });
        const data = await response.json();
        if (!response.ok || !(data.result > 0)) {
            alert(data.message || '저장할 수 없습니다. 목록을 새로고침해주세요.');
            return;
        }
        window.location.reload();
    } catch {
        alert('금칙어 변경을 저장하지 못했습니다. 다시 시도해주세요.');
    }
}
