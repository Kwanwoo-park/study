const imgDiv = document.querySelector('.imgDiv');
let file = [], fidx = 0;
let img;
let left, right, size, imageCounter;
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
    if (isPreparingImages || isPublishing || !file.length) return;
    const sale = paidPost.checked ? {
        price: postPrice.value, preview: postPreview.value.trim(), payoutAccount: payoutAccount.value,
    } : {};
    if (paidPost.checked) {
        if (!postPreview.reportValidity() || !postPrice.reportValidity()) return;
        if (!sale.preview) return alert('구매 전 소개를 입력해 주세요.');
        if (!sale.payoutAccount || payoutAccount.disabled) return alert('정산받을 입출금 계좌를 선택해 주세요.');
    }
    const terms = JSON.stringify(sale);
    setPublishing(true);
    try {
        const selectedVisibility = visibility.checked ? 'PUBLIC' : 'PRIVATE';
        if (!pendingPublish || pendingPublish.files !== file || pendingPublish.content !== content.value
            || pendingPublish.mode !== mode || pendingPublish.at !== at || pendingPublish.visibility !== selectedVisibility
            || pendingPublish.terms !== terms) {
            pendingPublish = {mode, at, terms, id: window.crypto?.randomUUID?.(), files: file, content: content.value, visibility: selectedVisibility};
        }
        const data = ImageUpload.buildFormData(file);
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
    const hasPhotos = file.length > 0;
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

function fnLeft() {
    if (fidx - 1 < 0)
        return;

    img.src = URL.createObjectURL(file[--fidx]);
    updateImageCounter();

    if (right.style.visibility === 'hidden')
        right.style.visibility = 'visible';

    if (fidx == 0)
        left.style.visibility = 'hidden';
}

function fnRight() {
    if (fidx + 1 >= size)
            return;

    img.src = URL.createObjectURL(file[++fidx]);
    updateImageCounter();

    if (left.style.visibility === 'hidden')
        left.style.visibility = 'visible';

    if (fidx == size - 1)
        right.style.visibility = 'hidden';
}

function updateImageCounter() {
    if (imageCounter)
        imageCounter.innerText = `${fidx + 1} / ${size}`;
}

function fnPrevious() {
    if (isPreparingImages || isPublishing) return;
    btn.style.display = 'inline';
    previous.style.display = 'none';

    left?.remove();
    right?.remove();
    img?.remove();
    imageCounter?.remove();
    left = right = img = imageCounter = null;

    file = [];
    fidx = 0;
    size = 0;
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
        file = await ImageUpload.snapshotFiles(selectedFiles.slice(0, maxSize));
    } catch (error) {
        console.error(error);
        input.value = '';
        alert("선택한 사진을 읽을 수 없습니다. 사진을 다시 선택하여 주십시오.");
        return;
    } finally {
        isPreparingImages = false;
        syncWriteControls();
    }

    size = file.length;

    btn.style.display = 'none';
    previous.style.display = 'flex';

    fidx = 0;

    img = document.createElement('img');
    img.src = URL.createObjectURL(file[fidx]);

    if (size > 1 && typeof initImageSwipe === 'function') {
        initImageSwipe(img, {
            canPrevious: () => fidx > 0,
            canNext: () => fidx < size - 1,
            onPrevious: fnLeft,
            onNext: fnRight,
        });
    }

    if (size > 1) {
        left = document.createElement('button');
        left.type = "button";
        left.className = "arrow";
        left.id = 'left';
        left.style.visibility = 'hidden';
        left.onclick = function () {
            fnLeft();
        };
        left.textContent = '←';

        right = document.createElement('button');
        right.type = "button";
        right.className = "arrow";
        right.id = 'right';
        right.onclick = function () {
            fnRight();
        };
        right.textContent = '→';

        imgDiv.append(left);
        imgDiv.append(img);
        imgDiv.append(right);

        imageCounter = document.createElement('span');
        imageCounter.className = 'image-counter';
        imageCounter.innerText = `1 / ${size}`;
        imgDiv.append(imageCounter);
    }
    else imgDiv.append(img);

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
