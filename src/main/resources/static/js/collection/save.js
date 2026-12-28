const upload = document.getElementById('upload');
const btn = document.getElementById('btn');
const reselectBtn = document.getElementById('reselectBtn');
const imgBtn = document.getElementById('imgBtn');
const submit = document.getElementById('submit');
const url = document.getElementById('url');
const description = document.getElementById('description');
const imgDiv = document.getElementById('imgDiv');
const container = document.querySelector('.container');
const imgGrid = document.querySelector('.imgGrid');
const collectionCount = document.getElementById('collection-count');
const searchForm = document.getElementById('collection-search');
const searchInput = document.getElementById('collection-search-query');
const searchClear = document.getElementById('collection-search-clear');
const listStatus = document.getElementById('collection-list-status');
const deleteDialog = document.getElementById('collection-delete-dialog');
const deletePreview = document.getElementById('collection-delete-preview');
const deleteName = document.getElementById('collection-delete-name');
const deleteError = document.getElementById('collection-delete-error');
const deleteCancel = document.getElementById('collection-delete-cancel');
const deleteConfirm = document.getElementById('collection-delete-confirm');
const selectMode = document.getElementById('collection-select');
const deleteSelected = document.getElementById('collection-remove-selected');
const selected = new Set();
let selecting = false;

const COLLECTION_LIMIT = 30;

let imgSrc = null;
let file;
let previewUrl = null;
let nextCursor = 1;
let listRequest = null;
let searchQuery = '';
let searchTimer;
let deleteTarget = null;
let isDeletingCollection = false;
let isPreparingImage = false;
let isSavingCollection = false;
let isUploadingImage = false;
const collectionCards = new Map();

function selectionCount() {
    deleteSelected.disabled = !selected.size;
    deleteSelected.textContent = selected.size + '개 삭제';
}

function setSelecting(active) {
    selecting = active;
    selected.clear();
    selectMode.textContent = selecting ? '선택 취소' : '여러 개 선택';
    selectMode.setAttribute('aria-pressed', String(selecting));
    deleteSelected.hidden = !selecting;
    selectionCount();
    for (const card of collectionCards.values()) {
        card.querySelector('.collection-item-delete').hidden = selecting;
        card.querySelector('.collection-choice').hidden = !selecting;
        card.querySelector('input').checked = false;
    }
}

selectMode.addEventListener('click', () => setSelecting(!selecting));
deleteSelected.addEventListener('click', () => {
    if (selected.size) openDeleteDialog([...selected], '선택한 소장본 ' + selected.size + '개');
});

window.addEventListener('load', loadMoreCollections);

btn.addEventListener('click', openImagePicker);
reselectBtn.addEventListener('click', openImagePicker);
searchInput.addEventListener('input', scheduleSearch);
searchInput.addEventListener('compositionend', scheduleSearch);
searchForm.addEventListener('submit', event => {
    event.preventDefault();
    searchCollections(true);
});
searchClear.addEventListener('click', () => {
    searchInput.value = '';
    searchCollections();
    searchInput.focus();
});
deleteConfirm.addEventListener('click', deleteCollection);
deleteCancel.addEventListener('click', () => deleteDialog.close());
deleteDialog.addEventListener('cancel', event => {
    if (isDeletingCollection) event.preventDefault();
});
deleteDialog.addEventListener('close', () => {
    if (deleteDialog.open) return;
    deleteTarget = null;
    if (searchInput.value.trim() !== searchQuery) searchCollections();
    else loadMoreAtBottom();
});
container.addEventListener('scroll', loadMoreAtBottom);

function scheduleSearch(event) {
    window.clearTimeout(searchTimer);
    searchClear.hidden = !searchInput.value;
    if (!event.isComposing) searchTimer = window.setTimeout(searchCollections, 250);
}

function searchCollections(force = false) {
    window.clearTimeout(searchTimer);
    searchClear.hidden = !searchInput.value;
    const query = searchInput.value.trim();
    if (deleteDialog.open || (!force && query === searchQuery)) return;

    if (selecting) setSelecting(false);
    listRequest?.abort();
    listRequest = null;
    searchQuery = query;
    nextCursor = 1;
    collectionCards.clear();
    imgGrid.replaceChildren();
    listStatus.textContent = query ? '소장본을 검색하는 중입니다.' : '소장본을 불러오는 중입니다.';
    loadMoreCollections();
}

function loadMoreAtBottom() {
    if (container.scrollTop + container.clientHeight >= container.scrollHeight - 1) loadMoreCollections();
}

async function loadMoreCollections() {
    if (!nextCursor || listRequest || isDeletingCollection) return;

    const request = new AbortController();
    listRequest = request;

    try {
        const filter = searchQuery ? `&query=${encodeURIComponent(searchQuery)}` : '';
        const response = await fetch(`/api/collection/load?cursor=${nextCursor - 1}&limit=${COLLECTION_LIMIT}${filter}`, {
            credentials: 'include',
            signal: request.signal,
        });

        const json = await response.json();
        if (request.signal.aborted) return;
        if (!response.ok || json.result <= 0) throw new Error(json.message || '소장본을 불러오지 못했습니다.');

        drawCollections(json.collection);
        nextCursor = json.nextCursor;
        updateListStatus();
    } catch (error) {
        if (!request.signal.aborted) listStatus.textContent = error.message || '소장본을 불러오지 못했습니다.';
    } finally {
        if (listRequest === request) listRequest = null;
    }
}

function drawCollections(collections) {
    collections.forEach((item) => {
        const id = String(item.id);
        if (collectionCards.has(id)) return;

        const wrapper = document.createElement('article');
        wrapper.className = 'mainImgDiv';
        wrapper.dataset.id = id;
        const name = item.description?.trim() || '';
        const link = collectionLink(item.url);
        const details = document.createElement(link ? 'a' : 'div');
        details.className = 'collection-item-content';
        if (link) {
            details.href = link;
            details.target = '_blank';
            details.rel = 'noopener noreferrer';
        }

        const image = document.createElement('img');
        image.className = 'main-image';
        image.src = item.imgSrc;
        image.alt = link && !name ? '소장본 링크 열기' : '';
        image.loading = 'lazy';
        details.append(image);

        if (name) {
            const desc = document.createElement('span');
            desc.className = 'main-desc';
            desc.textContent = name;
            details.append(desc);
        }

        const button = document.createElement('button');
        button.type = 'button';
        button.className = 'btn btn-outline-danger btn-sm collection-item-delete';
        button.textContent = '삭제';
        button.setAttribute('aria-label', name ? `${name} 삭제` : '소장본 삭제');
        button.addEventListener('click', () => openDeleteDialog([id], name, item.imgSrc));
        button.hidden = selecting;

        const choice = document.createElement('label');
        choice.className = 'collection-choice';
        choice.hidden = !selecting;
        const check = document.createElement('input');
        check.type = 'checkbox';
        check.setAttribute('aria-label', (name || '소장본') + ' 선택');
        check.addEventListener('change', () => {
            if (check.checked) selected.add(id);
            else selected.delete(id);
            selectionCount();
        });
        choice.append(check, '선택');
        details.addEventListener('click', event => {
            if (!selecting) return;
            event.preventDefault();
            check.click();
        });
        wrapper.append(details, button, choice);
        collectionCards.set(id, wrapper);
        imgGrid.append(wrapper);
    });
}

function collectionLink(value) {
    if (!value?.trim()) return null;
    try {
        const link = new URL(value, window.location.href);
        return ['https:', 'http:'].includes(link.protocol) ? link.href : null;
    } catch {
        return null;
    }
}

async function fnSave() {
    if (isPreparingImage || isSavingCollection || isUploadingImage) return;
    if (!file) return;

    isSavingCollection = true;
    updateImageControls();
    try {
        if (!await fnImgSave()) return;
        const data = {
            url: url.value,
            description: description.value,
            imgSrc: imgSrc
        };
        const response = await fetch(`/api/collection/save/collection`, {
            method: 'POST',
            headers: {
                "Content-Type": "application/json; charset=utf-8",
            },
            body: JSON.stringify(data),
            credentials: "include",
        });

        const json = await response.json();

        if (json.result > 0)
            window.location.reload();
        else
            alert("다시 시도하여주십시오");
    } catch (error) {
        console.error(error);
        alert("다시 시도하여주십시오");
    } finally {
        isSavingCollection = false;
        updateImageControls();
    }
}

async function fnImgSave() {
    if (isPreparingImage || isUploadingImage) return false;
    isUploadingImage = true;
    imgSrc = null;
    updateImageControls();

    try {
        const response = await fetch(`/api/collection/save/img`, {
            method: 'POST',
            body: ImageUpload.buildFormData([file]),
            credentials: "include",
        });

        const json = await response.json();

        if (!response.ok || !(json.result > 0) || !json.imgSrc) {
            alert(json.message || '사진 등록에 실패하였습니다');
            return false;
        }
        imgSrc = json.imgSrc;
        return true;
    } catch (error) {
        alert(error.message || "다시 시도하여주십시오");
        return false;
    } finally {
        isUploadingImage = false;
        updateImageControls();
    }
}

function openDeleteDialog(ids, name, imageUrl) {
    if (deleteDialog.open || isDeletingCollection) return;

    deleteTarget = ids;
    document.getElementById('collection-delete-title').textContent = ids.length > 1
        ? '소장본 ' + ids.length + '개를 삭제할까요?' : '이 소장본을 삭제할까요?';
    deleteName.textContent = name || '선택한 소장본';
    deletePreview.hidden = !imageUrl;
    if (imageUrl) deletePreview.src = imageUrl;
    deleteError.textContent = '';
    deleteDialog.showModal();
}

async function deleteCollection() {
    const ids = deleteTarget;
    if (!ids?.length || !deleteDialog.open || isDeletingCollection) return;

    isDeletingCollection = true;
    deleteCancel.disabled = deleteConfirm.disabled = true;
    deleteConfirm.textContent = '삭제 중…';
    deleteError.textContent = '';
    listRequest?.abort();
    listRequest = null;

    try {
        const response = await fetch('/api/collection/delete', {
            method: 'DELETE',
            headers: {
                "Content-Type": "application/json; charset=utf-8",
            },
            body: JSON.stringify(ids),
            credentials: 'include',
        });

        const json = await response.json();

        if (!response.ok || json.result <= 0) {
            deleteError.textContent = json.message || '삭제하지 못했습니다. 다시 시도해주세요.';
            return;
        }

        for (const id of ids) {
            collectionCards.get(id)?.remove();
            collectionCards.delete(id);
        }
        if (selecting) setSelecting(false);
        collectionCount.textContent = Math.max(0, Number(collectionCount.textContent) - ids.length);
        // The next page can shift after deletion because the server uses offsets.
        if (nextCursor) nextCursor = Math.floor(collectionCards.size / COLLECTION_LIMIT) + 1;
        updateListStatus();
        deleteDialog.close();
        imgGrid.focus({preventScroll: true});
    } catch (error) {
        deleteError.textContent = '삭제하지 못했습니다. 다시 시도해주세요.';
    } finally {
        isDeletingCollection = false;
        deleteCancel.disabled = deleteConfirm.disabled = false;
        deleteConfirm.textContent = '삭제';
        if (deleteDialog.open) deleteConfirm.focus();
    }
}

function updateListStatus() {
    listStatus.textContent = !nextCursor && collectionCards.size === 0
        ? (searchQuery ? '검색 결과가 없습니다.' : '아직 소장본이 없습니다.') : '';
}

async function fnLoad(input) {
    if (isPreparingImage || isSavingCollection || isUploadingImage) return;
    const selectedFile = input.files[0];
    if (!selectedFile) return;

    isPreparingImage = true;
    updateImageControls();
    try {
        const [snapshot] = await ImageUpload.snapshotFiles([selectedFile]);
        const nextPreviewUrl = URL.createObjectURL(snapshot);
        if (previewUrl) URL.revokeObjectURL(previewUrl);
        file = snapshot;
        imgSrc = null;
        previewUrl = nextPreviewUrl;
        input.value = '';

        const preview = document.createElement('img');
        preview.className = 'save-img';
        preview.src = previewUrl;
        preview.alt = '선택한 이미지 미리보기';

        btn.classList.add('is-hidden');
        reselectBtn.classList.remove('is-hidden');
        submit.classList.remove('is-hidden');

        const oldPreview = imgDiv.querySelector('.save-img');
        if (oldPreview) oldPreview.remove();
        imgDiv.insertBefore(preview, reselectBtn);
    } catch (error) {
        input.value = '';
        alert(error.message);
    } finally {
        isPreparingImage = false;
        updateImageControls();
    }
}

function updateImageControls() {
    const busy = isPreparingImage || isSavingCollection || isUploadingImage;
    [upload, btn, reselectBtn, submit, imgBtn].forEach(element => {
        element.disabled = busy;
    });
}

function openImagePicker() {
    if (isPreparingImage || isSavingCollection || isUploadingImage) return;

    upload.value = '';
    upload.click();
}
