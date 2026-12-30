import {bindCounter, bindSubmit, messageFor} from '../core/forms.mjs';

export function mountReport(window, format) {
    const {document, StudyClient} = window;
    const form = document.getElementById('reportForm');
    const targetTypeDisplay = document.getElementById('targetTypeDisplay');
    const targetIdDisplay = document.getElementById('targetIdDisplay');
    const word = document.getElementById('word');
    const reason = document.getElementById('reason');
    const reasonDetailGroup = document.getElementById('reasonDetailGroup');
    const reasonDetail = document.getElementById('reasonDetail');
    const reasonDetailCount = document.getElementById('reasonDetailCount');
    const description = document.getElementById('description');
    const snapshot = document.getElementById('snapshot');
    const descriptionCount = document.getElementById('descriptionCount');
    const message = document.getElementById('reportMessage');
    const submitButton = document.getElementById('submitButton');
    const showMessage = messageFor(message);
    const cancelButton = document.getElementById('cancelButton');

    targetTypeDisplay.textContent = format.target(targetTypeDisplay.dataset.value);
    if (targetTypeDisplay.dataset.value === 'CHAT_MESSAGE') loadChatSnapshot();
    const updateReasonDetailCount = bindCounter(reasonDetail, reasonDetailCount);
    bindCounter(description, descriptionCount);
    toggleReasonDetail();

    reason.addEventListener('change', toggleReasonDetail);
    cancelButton.addEventListener('click', moveToOriginalPage);
    bindSubmit(form, {button: submitButton, busyLabel: '제출 중', read: readReport, send: submitReport});

    async function loadChatSnapshot() {
        const room = new URLSearchParams(window.location.search).get('roomId');
        const id = targetIdDisplay.dataset.value;
        const valid = /^[a-zA-Z0-9_-]{1,128}$/;
        if (!room || !id || !valid.test(room) || !valid.test(id)) return;
        let edited = false;
        snapshot.addEventListener('input', () => { edited = true; }, {once: true});
        try {
            // Recheck room membership and message visibility without putting the text in the URL.
            const {message: source} = await StudyClient.getJson('/api/chat/message/' + id + '/reference?roomId=' + room,
                {cache: 'no-store', redirect: 'error'});
            if (edited || snapshot.value || submitButton.disabled || source?.id !== id || source.status !== 'ACTIVE') return;
            if (typeof source.message === 'string') snapshot.value = source.message.slice(0, 2000);
        } catch { /* The optional snapshot can still be entered by hand. */ }
    }

    function toggleReasonDetail() {
        const isEtc = reason.value === 'ETC';
        reasonDetailGroup.classList.toggle('is-hidden', !isEtc);
        reasonDetail.required = isEtc;

        if (!isEtc) {
            reasonDetail.value = '';
            updateReasonDetailCount();
        }
    }

    function readReport() {
        const payload = {
            targetType: targetTypeDisplay.dataset.value || '',
            targetId: word ? word.value.trim() : (targetIdDisplay.dataset.value || '').trim(),
            reason: reason.value,
            reasonDetail: reasonDetail.value.trim(),
            description: description.value.trim(),
            snapshot: snapshot.value.trim()
        };

        const validationMessage = validate(payload);
        if (validationMessage) {
            showMessage(validationMessage, 'error');
            return;
        }

        return payload;
    }

    async function submitReport(payload) {
        showMessage('신고를 제출하는 중입니다.', '');
        try {
            const response = await StudyClient.request('/api/report', {
                method: 'POST', credentials: 'include', jsonBody: payload
            });
            const json = await response.json().catch(() => ({}));

            if (response.status === 401) {
                showMessage('로그인이 필요합니다. 로그인 후 다시 신고해주세요.', 'error');
                return;
            }

            if (response.status === 409) {
                if (word) {
                    showMessage('이미 접수되었거나 등록된 단어입니다.', 'error');
                    word.focus();
                    return;
                }
                showMessage('이미 신고한 대상입니다.', 'error');
                moveToOriginalPage();
                return;
            }

            if (!response.ok || json.result < 0) {
                showMessage(json.message || '신고 제출에 실패했습니다. 다시 시도해주세요.', 'error');
                return;
            }

            if (word) {
                window.location.href = '/report/my';
                return;
            }
            showMessage('신고가 접수되었습니다.', 'success');
            moveToOriginalPage();
        } catch (error) {
            console.error(error);
            showMessage('신고 제출에 실패했습니다. 다시 시도해주세요.', 'error');
        }
    }

    function validate(payload) {
        if (!payload.targetType) return '신고 대상을 선택해주세요.';
        if (!payload.targetId) return word ? '신청할 단어를 입력해주세요.' : '대상 ID를 입력해주세요.';
        if (!payload.reason) return '신고 사유를 선택해주세요.';
        if (payload.reason === 'ETC' && !payload.reasonDetail) return '기타 신고 사유를 입력해주세요.';
        if (payload.reasonDetail.length > 200) return '기타 신고 사유는 200자 이하로 입력해주세요.';
        if (!payload.description) return '상세 내용을 입력해주세요.';
        if (payload.description.length > 1000) return '상세 내용은 1000자 이하로 입력해주세요.';
        if (payload.targetId.length > 100) return word ? '단어는 100자 이하로 입력해주세요.' : '대상 ID는 100자 이하로 입력해주세요.';
        return '';
    }

    function moveToOriginalPage() {
        const returnUrl = getSafeReturnUrl();
        if (returnUrl) {
            window.location.href = returnUrl;
            return;
        }

        if (document.referrer) {
            try {
                const referrer = new URL(document.referrer);
                if (referrer.origin === window.location.origin && referrer.pathname !== window.location.pathname) {
                    window.location.href = referrer.href;
                    return;
                }
            } catch (error) {
                // Ignore invalid referrer values and fall back to browser history.
            }
        }

        if (window.history.length > 1) {
            window.history.back();
            return;
        }

        window.location.href = '/';
    }

    function getSafeReturnUrl() {
        const requestedUrl = new URLSearchParams(window.location.search).get('returnUrl');
        if (!requestedUrl) return null;

        try {
            const resolvedUrl = new URL(requestedUrl, window.location.origin);
            if (resolvedUrl.origin !== window.location.origin || resolvedUrl.pathname === '/report') {
                return null;
            }
            return `${resolvedUrl.pathname}${resolvedUrl.search}${resolvedUrl.hash}`;
        } catch (error) {
            return null;
        }
    }
}

if (typeof window !== 'undefined') mountReport(window, ReportFormat);
