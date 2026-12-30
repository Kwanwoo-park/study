const imgDiv = document.querySelector('.imgDiv');
let photos = [];
let clearPhotoPreview;
let isPreparingImages = false;
let isPublishing = false;
let pendingPublish;

const upload = document.getElementById("upload");
const btn = document.getElementById("btn");
const previous = document.getElementById('previous');
const submit = document.getElementById('submit');
const content = document.getElementById('content');
const visibility = document.getElementById('visibility');
const photoHint = document.getElementById('photoHint');
const boardDraft = window.TextDraft?.bind(document.getElementById('boardWriteForm'));
const paidPost = document.getElementById('paidPost');
const saleFields = document.getElementById('saleFields');
const postPrice = document.getElementById('postPrice');
const postPreview = document.getElementById('postPreview');
const payoutAccount = document.getElementById('payoutAccount');

btn.addEventListener('click', () => upload.click());
paidPost.addEventListener('change', syncSale);
syncSale();
syncWriteControls();

function syncSale() {
    saleFields.hidden = saleFields.disabled = !paidPost.checked;
    if (paidPost.checked && payoutAccount.disabled) {
        window.BoardPayment.loadAccounts(payoutAccount, document.getElementById('payoutStatus'));
    }
}

function confirmSale(mode) {
    if (!paidPost.checked) return {};
    if (!postPreview.reportValidity() || !postPrice.reportValidity()) return;
    const sale = {
        price: postPrice.value,
        preview: postPreview.value.trim(),
        payoutAccount: payoutAccount.value,
    };
    if (!sale.preview) {
        alert('구매 전 소개를 입력해 주세요.');
        return;
    }
    if (!sale.payoutAccount || payoutAccount.disabled) {
        alert('정산받을 입출금 계좌를 선택해 주세요.');
        return;
    }
    const action = {draft: '임시 저장', schedule: '예약'}[mode] || '게시';
    const price = StudyUI.won(sale.price);
    const message = '유료 게시글을 ' + action + '할까요?\n\n판매가 ' + price +
        '\n정산 계좌 끝자리 ' + sale.payoutAccount.slice(-4) + '\n구매 전 소개\n' + sale.preview;
    if (confirm(message)) return sale;
}

function publishForm(mode, at, sale) {
    const fields = {content: content.value, ...sale};
    if (mode === 'draft') fields.draft = 'true';
    if (at) fields.publishAt = at;
    fields.visibility = visibility.checked ? 'PUBLIC' : 'PRIVATE';

    // Reuse the publish ID only for retries with the same fields and file selection.
    const signature = JSON.stringify({mode, fields});
    if (!pendingPublish || pendingPublish.files !== photos || pendingPublish.signature !== signature) {
        pendingPublish = {id: window.crypto?.randomUUID?.(), files: photos, signature};
    }
    const data = ImageUpload.buildFormData(photos);
    if (pendingPublish.id) data.append('publishId', pendingPublish.id);
    for (const [key, value] of Object.entries(fields)) data.append(key, value);
    return data;
}

async function fnSave(mode = 'live') {
    const at = mode === 'schedule' ? document.getElementById('publishAt').value : '';
    if (mode === 'schedule' && !at) return alert('예약 시각을 선택해 주세요.');
    if (isPreparingImages || isPublishing || !photos.length) return;
    const sale = confirmSale(mode);
    if (!sale) return;

    setPublishing(true);
    try {
        const response = await StudyClient.request('/api/board/write', {
            method: 'POST',
            body: publishForm(mode, at, sale),
            credentials: 'include',
        });
        if (response.status === 413) return alert('서버의 업로드 용량 제한을 초과했어요. 파일 크기를 줄여 주세요.');
        const result = await response.json();
        if (response.ok && result.result > 0) {
            pendingPublish = null;
            boardDraft?.clear();
            alert('게시글이 저장되었습니다.');
            window.location.href = mode === 'live' ? '/board/main' : '/studio#posts';
            return;
        }
        if (result.result === -3) {
            alert('금칙어를 사용하여 계정이 정지되었습니다');
            window.location.reload();
            return;
        }
        alert(result.message || '게시글을 저장하지 못했습니다.');
    } catch (error) {
        alert('게시글을 저장하지 못했습니다. 다시 시도해 주세요.');
    } finally {
        setPublishing(false);
    }
}

function setPublishing(active) {
    isPublishing = active;
    syncWriteControls();
}

function syncWriteControls() {
    const hasPhotos = photos.length > 0;
    const busy = isPreparingImages || isPublishing;

    upload.disabled = btn.disabled = previous.disabled = busy;
    submit.disabled = busy || !hasPhotos;
    document.querySelectorAll?.('[data-shelf]')?.forEach(b => b.disabled = submit.disabled);
    visibility.disabled = isPublishing;
    paidPost.disabled = isPublishing;
    saleFields.disabled = isPublishing || !paidPost.checked;
    content.disabled = isPreparingImages || !hasPhotos;
    content.readOnly = isPublishing;
    photoHint.hidden = hasPhotos && !isPreparingImages;
    photoHint.textContent = isPreparingImages
        ? '첨부 파일을 준비하고 있어요.'
        : '본문을 작성하려면 먼저 사진이나 동영상을 선택해 주세요.';
}

function showPhotos(files) {
    const preview = ImageUpload.createPreview();
    const image = document.createElement('img');
    const video = files.some(file => StudyUI.isVideoSource(file.name))
        ? StudyUI.videoPlayer('동영상 미리보기', 'metadata') : null;
    const media = video ? [image, video] : [image];
    let index = 0;
    let removed = false;

    function arrow(id, label, step) {
        const button = document.createElement('button');
        button.type = 'button';
        button.className = 'arrow';
        button.id = id;
        button.onclick = () => show(index + step);
        button.textContent = label;
        return button;
    }

    const left = arrow('left', '←', -1);
    const right = arrow('right', '→', 1);
    const counter = document.createElement('span');
    counter.className = 'image-counter';

    function show(next) {
        // A swipe animation may finish after the user has reset the picker.
        if (removed || next < 0 || next >= files.length) return;
        index = next;
        const file = files[index];
        const movie = StudyUI.isVideoSource(file.name);
        if (video) {
            if (video.src) StudyUI.releaseVideo(video);
            video.hidden = !movie;
        }
        image.hidden = movie;
        if (movie) video.src = preview.replace(file);
        else {
            image.alt = file.name;
            image.src = preview.replace(file);
        }
        left.style.visibility = index === 0 ? 'hidden' : 'visible';
        right.style.visibility = index === files.length - 1 ? 'hidden' : 'visible';
        counter.innerText = `${index + 1} / ${files.length}`;
    }

    show(0);
    if (files.length === 1) {
        imgDiv.append(...media);
    } else {
        if (typeof initImageSwipe === 'function') {
            initImageSwipe(image, {
                canPrevious: () => index > 0,
                canNext: () => index < files.length - 1,
                onPrevious: () => show(index - 1),
                onNext: () => show(index + 1),
            });
        }
        imgDiv.append(left, ...media, right, counter);
    }

    return () => {
        removed = true;
        StudyUI.releaseVideo(video);
        preview.clear();
        for (const element of [left, ...media, right, counter]) element.remove();
    };
}

function fnPrevious() {
    if (isPreparingImages || isPublishing) return;
    btn.style.display = 'inline';
    previous.style.display = 'none';
    clearPhotoPreview?.();
    clearPhotoPreview = null;
    pendingPublish = null;
    photos = [];
    upload.value = '';
    syncWriteControls();
}

async function fnLoad(input) {
    if (isPreparingImages || isPublishing) return;
    const selectedFiles = Array.from(input.files);
    if (selectedFiles.length === 0) {
        return;
    }

    isPreparingImages = true;
    syncWriteControls();
    try {
        photos = await ImageUpload.boardFiles(selectedFiles);
    } catch (error) {
        input.value = '';
        alert(error.message);
        return;
    } finally {
        isPreparingImages = false;
        syncWriteControls();
    }

    clearPhotoPreview?.();
    clearPhotoPreview = showPhotos(photos);
    btn.style.display = 'none';
    previous.style.display = 'flex';
}

// A one-time, tab-local handoff. Reuse the normal preview and publishing path.
async function loadRooftopPhoto() {
    if (typeof location === 'undefined' || !location.hash?.startsWith('#roof-')) return;
    try {
        const saved = JSON.parse(sessionStorage.getItem('roof.photo'));
        if (!saved || location.hash !== '#roof-' + saved.key) return;
        sessionStorage.removeItem('roof.photo');
        if (Date.now() - saved.at > 300_000 || !saved.photo.startsWith('data:image/jpeg;base64,')) return;

        const bytes = Uint8Array.from(atob(saved.photo.split(',')[1]), char => char.charCodeAt(0));
        const photo = new File([bytes], 'rooftop.jpg', {type: 'image/jpeg'});
        await fnLoad({files: [photo]});
    } catch {
        alert('옥상 사진을 불러오지 못했어요. 다시 촬영해 주세요.');
    }
}

loadRooftopPhoto();
