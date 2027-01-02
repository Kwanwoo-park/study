(function(global) {
    'use strict';

    const readErrorMessage = '선택한 사진을 읽을 수 없습니다. 사진을 다시 선택하여 주십시오.';
    const mb = 1024 * 1024;

    function resolveFileName(file, index) {
        const originalName = typeof file.name === 'string' ? file.name.trim() : '';
        if (originalName) return originalName;

        const extensionByType = {
            'image/jpeg': 'jpg',
            'image/png': 'png',
            'image/gif': 'gif',
            'video/mp4': 'mp4',
            'video/quicktime': 'mov',
        };
        const extension = extensionByType[file.type] || 'bin';
        return `mobile-image-${Date.now()}-${index}.${extension}`;
    }

    async function snapshotFile(file, index) {
        if (file.size > 100 * mb) throw new Error('사진은 파일당 100MB까지 올릴 수 있어요.');
        // Keep large files backed by the picker instead of copying a whole batch into JS.
        if (file.size > 5 * mb) return file;
        try {
            // Retain the bytes, not the photo picker's temporary file reference.
            const bytes = await file.arrayBuffer();
            if (bytes.byteLength === 0) throw new Error(readErrorMessage);

            return new File([bytes], resolveFileName(file, index), {
                type: file.type || 'application/octet-stream',
                lastModified: file.lastModified || Date.now(),
            });
        } catch (error) {
            throw new Error(readErrorMessage);
        }
    }

    async function snapshotFiles(files) {
        return Promise.all(Array.from(files).map(snapshotFile));
    }

    async function boardFiles(files, selected = []) {
        const all = [...selected, ...files];
        if (all.length > 10) throw new Error('사진과 동영상은 한 번에 최대 10개까지 선택할 수 있어요.');
        const names = files.map(resolveFileName);
        if (names.some(name => !/\.(jpe?g|png|gif|mp4|mov)$/i.test(name))) {
            throw new Error('JPG, PNG, GIF 사진이나 MP4, MOV 동영상을 선택해 주세요.');
        }
        if (files.some(file => !file.size || file.size > 100 * mb)) {
            throw new Error('빈 파일은 올릴 수 없어요. 파일당 100MB 이하로 선택해 주세요.');
        }
        if (all.reduce((total, file) => total + file.size, 0) > 1024 * mb) {
            throw new Error('첨부 파일은 한 번에 총 1GB까지 올릴 수 있어요.');
        }
        // Small photos still need a snapshot on mobile pickers with short-lived handles.
        return Promise.all(files.map((file, index) => {
            const name = names[index];
            if (file.size <= 5 * mb && !global.StudyUI.isVideoSource(name)) return snapshotFile(file, index);
            return name === file.name ? file : new File([file], name, {type: file.type});
        }));
    }

    function buildFormData(files) {
        const images = Array.from(files);
        if (images.length === 0 || images.some(file => !(file instanceof Blob) || file.size === 0)) {
            throw new Error('업로드할 파일을 다시 선택해 주세요.');
        }

        const formData = new FormData();
        images.forEach((file, index) => {
            formData.append('file', file, resolveFileName(file, index));
        });
        return formData;
    }

    // Preserve the raw response so each screen can handle its own error codes and receipts.
    function send(url, files, method = 'POST') {
        return StudyClient.request(url, {method, credentials: 'include', body: buildFormData(files)});
    }

    function createPreview() {
        let url;

        function clear() {
            if (url) URL.revokeObjectURL(url);
            url = null;
        }

        function replace(file) {
            const next = URL.createObjectURL(file);
            clear();
            url = next;
            return url;
        }

        return {replace, clear};
    }

    function singleImage({input, controls, showPreview, missingMessage}) {
        const preview = createPreview();
        let file;
        let busy = false;

        function setBusy(active) {
            busy = input.disabled = active;
            for (const control of controls) control.disabled = active;
        }

        async function load() {
            if (busy || !input.files[0]) return;
            setBusy(true);
            try {
                // Keep the previous selection if the picker can no longer read the new file.
                const snapshot = await snapshotFile(input.files[0], 0);
                const url = preview.replace(snapshot);
                file = snapshot;
                showPreview(url);
            } catch (error) {
                alert(error.message);
            } finally {
                input.value = '';
                setBusy(false);
            }
        }

        async function save(send) {
            if (busy) return;
            if (!file) {
                if (missingMessage) alert(missingMessage);
                return;
            }
            setBusy(true);
            try {
                return await send(file);
            } finally {
                setBusy(false);
            }
        }

        return {load, save};
    }

    global.ImageUpload = Object.freeze({ snapshotFiles, boardFiles, buildFormData, send, createPreview, singleImage });
})(window);
