document.addEventListener('DOMContentLoaded', function() {
    const form = document.getElementById('diaryForm');
    const draft = window.TextDraft?.bind(form);
    const maxImageCount = 10;
    const imageInput = document.getElementById('imageInput');
    const imageSelectButton = document.getElementById('imageSelectButton');
    const imagePreviewList = document.getElementById('imagePreviewList');
    const imageCount = document.getElementById('imageCount');
    const titleField = document.getElementById('title');
    const contentField = document.getElementById('content');
    const initialImageCount = imagePreviewList.querySelectorAll('[data-existing-url]').length;
    const submitButton = form.querySelector('button[type="submit"]');
    const deleteButton = document.getElementById('diaryDeleteButton');
    const uploadedImages = new WeakMap();
    let selectedFiles = [];
    let isPreparingImages = false;
    let isSaving = false;
    let leaving = false;

    function needsConfirmation() {
        if (isSaving || isPreparingImages || selectedFiles.length ||
            imagePreviewList.querySelectorAll('[data-existing-url]').length !== initialImageCount) return true;
        return draft?.hasUnsavedChanges?.() ??
            (titleField.value !== titleField.defaultValue || contentField.value !== contentField.defaultValue);
    }

    function leaveDiary(event) {
        if (event.defaultPrevented || event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) return;
        if (isSaving || isPreparingImages) {
            event.preventDefault();
            showMessage('처리가 끝나면 이동해 주세요.');
        } else if (needsConfirmation()) {
            if (confirm('저장하지 않은 글이나 사진 변경사항이 사라집니다. 이동할까요?')) leaving = true;
            else event.preventDefault();
        }
    }
    document.getElementById('diaryListLink').addEventListener('click', leaveDiary);
    document.getElementById('record-tabs').addEventListener('click', event => {
        if (event.target.closest('a[href]')) leaveDiary(event);
    });
    window.addEventListener('pageshow', () => { leaving = false; });
    window.addEventListener('beforeunload', event => {
        if (leaving || !needsConfirmation()) return;
        event.preventDefault();
        event.returnValue = '';
    });

    function updateImageCount() {
        const count = imagePreviewList.querySelectorAll('.image-preview-item').length;
        imageCount.textContent = `${count} / ${maxImageCount}`;
        const busy = isPreparingImages || isSaving;
        imageSelectButton.disabled = busy || count >= maxImageCount;
        imageInput.disabled = busy;
        submitButton.disabled = busy;
        titleField.readOnly = contentField.readOnly = isSaving;
        if (deleteButton) deleteButton.disabled = busy;
        imagePreviewList.querySelectorAll('.image-remove-button').forEach(button => {
            button.disabled = busy;
        });
    }

    const photo = document.getElementById('diaryPhoto');
    imagePreviewList.addEventListener('click', event => {
        const open = event.target.closest('.image-open-button');
        if (!open) return;
        photo.querySelector('img').src = open.querySelector('img').src;
        photo.showModal();
    });
    photo.addEventListener('close', () => photo.querySelector('img').removeAttribute('src'));

    function addImagePreview(file) {
        const previewUrl = URL.createObjectURL(file);
        const item = document.createElement('div');
        item.className = 'image-preview-item';

        const image = document.createElement('img');
        image.src = previewUrl;
        image.alt = '새 일기 이미지 미리보기';

        const removeButton = document.createElement('button');
        removeButton.type = 'button';
        removeButton.className = 'image-remove-button';
        removeButton.setAttribute('aria-label', '이미지 제거');
        removeButton.textContent = '×';
        removeButton.addEventListener('click', function() {
            if (isPreparingImages || isSaving) return;
            selectedFiles = selectedFiles.filter(selectedFile => selectedFile !== file);
            URL.revokeObjectURL(previewUrl);
            item.remove();
            updateImageCount();
        });

        const open = document.createElement('button');
        open.type = 'button';
        open.className = 'image-open-button';
        open.setAttribute('aria-label', '일기 사진 크게 보기');
        open.append(image);
        item.append(open, removeButton);
        imagePreviewList.append(item);
    }

    imagePreviewList.querySelectorAll('[data-existing-url] .image-remove-button').forEach(function(button) {
        button.addEventListener('click', function() {
            if (isPreparingImages || isSaving) return;
            button.closest('.image-preview-item').remove();
            updateImageCount();
        });
    });

    imageSelectButton.addEventListener('click', function() {
        if (isPreparingImages || isSaving) return;
        imageInput.click();
    });

    imageInput.addEventListener('change', async function() {
        if (isPreparingImages || isSaving) return;
        const currentCount = imagePreviewList.querySelectorAll('.image-preview-item').length;
        const availableCount = maxImageCount - currentCount;
        const files = Array.from(imageInput.files);
        if (files.length === 0) return;

        if (files.length > availableCount) {
            showMessage(`이미지는 최대 ${maxImageCount}장까지 추가할 수 있습니다.`);
        }

        isPreparingImages = true;
        updateImageCount();
        try {
            const snapshots = await ImageUpload.snapshotFiles(files.slice(0, availableCount));
            snapshots.forEach(function(file) {
                selectedFiles.push(file);
                addImagePreview(file);
            });
            imageInput.value = '';
        } catch (error) {
            imageInput.value = '';
            showMessage(error.message);
        } finally {
            isPreparingImages = false;
            updateImageCount();
        }
    });

    function showMessage(message) {
        const messageElement = document.getElementById('diaryMessage');
        messageElement.className = 'alert alert-danger';
        messageElement.textContent = message;
    }

    async function requestDiary(url, options, fallback) {
        const body = await StudyClient.json(url, {credentials: 'include', ...options}, {fallback});
        if (body.result <= 0) throw new Error(body.message || fallback);
        return body;
    }

    async function uploadImages() {
        const pending = selectedFiles.filter(file => !uploadedImages.has(file));
        if (pending.length) {
            const {imageUrls} = await requestDiary('/api/diary/image/upload', {
                method: 'POST',
                body: ImageUpload.buildFormData(pending)
            }, '이미지를 업로드하지 못했습니다');
            if (!Array.isArray(imageUrls) || imageUrls.length !== pending.length ||
                imageUrls.some(url => typeof url !== 'string' || !url.trim())) {
                throw new Error('업로드된 사진을 확인할 수 없습니다.');
            }
            pending.forEach((file, index) => uploadedImages.set(file, imageUrls[index]));
        }
        return selectedFiles.map(file => uploadedImages.get(file));
    }

    async function saveDiary(diaryId) {
        const uploadedImageUrls = await uploadImages();
        const existingImageUrls = Array.from(imagePreviewList.querySelectorAll('[data-existing-url]'))
                .map(item => item.dataset.existingUrl);
        const payload = {
            title: titleField.value.trim(),
            content: contentField.value,
            images: existingImageUrls.concat(uploadedImageUrls).map(imageUrl => ({imageUrl}))
        };
        if (diaryId) payload.id = Number(diaryId);

        return requestDiary(diaryId ? '/api/diary/update' : '/api/diary/write', {
            method: diaryId ? 'PATCH' : 'POST',
            jsonBody: payload
        }, '일기를 저장하지 못했습니다');
    }

    async function submitDiary(action) {
        if (isPreparingImages || isSaving) return;
        const diaryId = form.dataset.diaryId;
        const deleting = action === 'delete';
        if (deleting && (!diaryId || !confirm('이 일기를 삭제하시겠습니까?'))) return;

        isSaving = true;
        updateImageCount();
        try {
            if (deleting) {
                await requestDiary(`/api/diary/${encodeURIComponent(diaryId)}`, {
                    method: 'DELETE'
                }, '일기를 삭제하지 못했습니다');
            } else {
                await saveDiary(diaryId);
            }
            draft?.clear();
            leaving = true;
            window.location.href = '/diary/list';
        } catch (error) {
            showMessage(error.message);
        } finally {
            isSaving = false;
            updateImageCount();
        }
    }

    form.addEventListener('submit', event => {
        event.preventDefault();
        return submitDiary('save');
    });

    deleteButton?.addEventListener('click', () => submitDiary('delete'));

    document.addEventListener('keydown', function(event) {
        const saveShortcut = (event.metaKey || event.ctrlKey) && !event.shiftKey && !event.altKey
                && event.key.toLowerCase() === 's';
        if (!saveShortcut) return;

        event.preventDefault();
        if (!event.repeat && !event.isComposing) submitButton.click();
    });

    updateImageCount();
});
