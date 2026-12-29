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

const maxSize = 10;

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

async function fnSave(mode = 'live') {
    const at = mode === 'schedule' ? document.getElementById('publishAt').value : '';
    if (mode === 'schedule' && !at) return alert('예약 시각을 선택해 주세요.');
    if (isPreparingImages || isPublishing || !photos.length) return;
    const sale = paidPost.checked ? {
        price: postPrice.value, preview: postPreview.value.trim(), payoutAccount: payoutAccount.value,
    } : {};
    if (paidPost.checked) {
        if (!postPreview.reportValidity() || !postPrice.reportValidity()) return;
        if (!sale.preview) return alert('구매 전 소개를 입력해 주세요.');
        if (!sale.payoutAccount || payoutAccount.disabled) return alert('정산받을 입출금 계좌를 선택해 주세요.');
        const action = mode === 'draft' ? '임시 저장' : mode === 'schedule' ? '예약' : '게시';
        const price = Number(sale.price).toLocaleString('ko-KR');
        if (!confirm('유료 게시글을 ' + action + '할까요?\n\n판매가 ' + price + '원\n정산 계좌 끝자리 ' +
                sale.payoutAccount.slice(-4) + '\n구매 전 소개\n' + sale.preview)) return;
    }
    const terms = JSON.stringify(sale);
    setPublishing(true);
    try {
        const selectedVisibility = visibility.checked ? 'PUBLIC' : 'PRIVATE';
        if (!pendingPublish || pendingPublish.files !== photos || pendingPublish.content !== content.value
            || pendingPublish.mode !== mode || pendingPublish.at !== at || pendingPublish.visibility !== selectedVisibility
            || pendingPublish.terms !== terms) {
            pendingPublish = {mode, at, terms, id: window.crypto?.randomUUID?.(), files: photos, content: content.value, visibility: selectedVisibility};
        }
        const data = ImageUpload.buildFormData(photos);
        if (pendingPublish.id) data.append('publishId', pendingPublish.id);
        data.append('content', content.value);
        for (const [key, value] of Object.entries(sale)) data.append(key, value);
        if (mode === 'draft') data.append('draft', 'true');
        if (at) data.append('publishAt', at);
        data.append('visibility', selectedVisibility);
        const response = await fetch('/api/board/write', {
            method: 'POST',
            body: data,
            credentials: 'include',
        });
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
        ? '선택한 사진을 준비하고 있어요.'
        : '본문을 작성하려면 먼저 사진을 선택해 주세요.';
}

function showPhotos(files) {
    const preview = ImageUpload.createPreview();
    const image = document.createElement('img');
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
        image.src = preview.replace(files[index]);
        left.style.visibility = index === 0 ? 'hidden' : 'visible';
        right.style.visibility = index === files.length - 1 ? 'hidden' : 'visible';
        counter.innerText = `${index + 1} / ${files.length}`;
    }

    show(0);
    if (files.length === 1) {
        imgDiv.append(image);
    } else {
        if (typeof initImageSwipe === 'function') {
            initImageSwipe(image, {
                canPrevious: () => index > 0,
                canNext: () => index < files.length - 1,
                onPrevious: () => show(index - 1),
                onNext: () => show(index + 1),
            });
        }
        imgDiv.append(left, image, right, counter);
    }

    return () => {
        removed = true;
        preview.clear();
        for (const element of [left, image, right, counter]) element.remove();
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

    if (selectedFiles.length > maxSize) {
        alert('최대 ' + maxSize + "장의 사진만 업로드가 가능합니다")
    }

    isPreparingImages = true;
    syncWriteControls();
    try {
        photos = await ImageUpload.snapshotFiles(selectedFiles.slice(0, maxSize));
    } catch (error) {
        console.error(error);
        input.value = '';
        alert("선택한 사진을 읽을 수 없습니다. 사진을 다시 선택하여 주십시오.");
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
if (typeof location!=='undefined' && location.hash?.startsWith('#roof-')) {
    (async()=>{
        try {
            const saved=JSON.parse(sessionStorage.getItem('roof.photo'));
            if(!saved || location.hash!=='#roof-'+saved.key) return;
            sessionStorage.removeItem('roof.photo');
            if(Date.now()-saved.at>300000 || !saved.photo.startsWith('data:image/jpeg;base64,')) return;
            const bytes=Uint8Array.from(atob(saved.photo.split(',')[1]),c=>c.charCodeAt(0));
            await fnLoad({files:[new File([bytes],'rooftop.jpg',{type:'image/jpeg'})]});
        } catch { alert('옥상 사진을 불러오지 못했어요. 다시 촬영해 주세요.'); }
    })();
}
