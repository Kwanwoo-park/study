// A text check or image upload prepares one outgoing message. Retries reuse it unchanged.
function createChatSender({roomId, censoredMessage, connected, sendFrame, onReceipt, isMine}) {
    const MAX_IMAGES = 10;
    const RECEIPT_DELAY_MS = 8000;
    const upload = document.getElementById('upload');
    const imageButton = document.getElementById('btn');
    const status = document.getElementById('chat-send-status');
    const retry = document.getElementById('chat-send-retry');
    const dismiss = document.getElementById('chat-send-dismiss');
    let preparing = false;
    let pending = null;
    let receiptTimer;
    let attempt = 0;

    imageButton.addEventListener('click', () => upload.click());
    retry.addEventListener('click', sendPending);
    dismiss.addEventListener('click', finish);

    function showStatus(message, canRetry = false) {
        status.textContent = message;
        retry.hidden = !canRetry;
        dismiss.hidden = !canRetry;
    }

    function stopReceiptCheck() {
        clearTimeout(receiptTimer);
        attempt++;
    }

    function finish() {
        stopReceiptCheck();
        pending = null;
        showStatus('');
    }

    function acknowledge(message) {
        if (pending && pending.id === message.id && isMine(message)) finish();
    }

    function rateLimited(message) {
        stopReceiptCheck();
        showStatus(message, Boolean(pending));
    }

    function sendPending() {
        if (!pending) return;
        stopReceiptCheck();
        if (!connected()) {
            showStatus('연결이 끊겼어요. 연결된 후 다시 시도해 주세요.', true);
            return;
        }
        try {
            showStatus('전송 중…');
            const wait = sendFrame('/api/chat/message/send', pending);
            if (wait > 0) {
                showStatus(Math.ceil(wait / 1000) + '초 후 다시 전송해 주세요.', true);
                return;
            }
            receiptTimer = setTimeout(checkReceipt, RECEIPT_DELAY_MS);
        } catch {
            showStatus('전송에 실패했어요. 다시 시도해 주세요.', true);
        }
    }

    async function checkReceipt() {
        if (!pending) return;
        stopReceiptCheck();
        const currentAttempt = attempt;
        const id = encodeURIComponent(pending.id);
        try {
            const response = await fetch(`/api/chat/message/${id}/receipt?roomId=${encodeURIComponent(roomId)}`,
                {credentials: 'include'});
            if (response.ok) {
                onReceipt(await response.json());
                return;
            }
        } catch (error) {
            console.error('메시지 저장 확인 오류:', error);
        }
        // An older failed check must not overwrite a retry, a dismissal or a live acknowledgement.
        if (attempt === currentAttempt) showStatus('저장 여부를 확인하지 못했어요. 다시 시도해 주세요.', true);
    }

    async function sendText() {
        if (preparing || pending) return;
        const input = document.getElementById('chat');
        const content = input.value;
        const replyToId = window.ChatQuotes?.current();
        if (!content.trim()) return;
        if (!connected()) {
            showStatus('연결된 후 다시 전송해 주세요.');
            return;
        }

        preparing = true;
        try {
            const response = await fetch('/api/chat/message/check', {
                method: 'POST', credentials: 'include',
                headers: {'Content-Type': 'application/json'},
                body: JSON.stringify({message: content})
            });
            const data = await response.json();
            if (data.result === -3) {
                alert('금칙어를 사용하여 계정이 정지되었습니다');
                window.location.reload();
                return;
            }
            const censored = data.result === -1 || data.result === -2;
            if (!censored && (!response.ok || data.result !== 1)) {
                throw new Error(data.message || '메시지를 보낼 수 없습니다.');
            }
            pending = {id: crypto.randomUUID(), type: 'TALK', roomId, message: censored ? censoredMessage : content};
            if (replyToId) {
                pending.replyToId = replyToId;
                window.ChatQuotes.clear(replyToId);
            }
            if (input.value === content) input.value = '';
            sendPending();
        } catch (error) {
            showStatus(error.message || '메시지를 보내지 못했습니다.');
        } finally {
            preparing = false;
        }
    }

    async function sendImages(input) {
        if (preparing || pending) return;
        const selectedFiles = Array.from(input.files);
        if (selectedFiles.length === 0) return;

        if (selectedFiles.length > MAX_IMAGES) {
            alert('최대 ' + MAX_IMAGES + "장의 사진만 업로드가 가능합니다");
        }

        preparing = true;
        input.disabled = true;
        imageButton.disabled = true;
        try {
            const files = await ImageUpload.snapshotFiles(selectedFiles.slice(0, MAX_IMAGES));
            input.value = '';
            const response = await fetch(`/api/chat/sendImage?roomId=${encodeURIComponent(roomId)}`, {
                method: 'POST',
                body: ImageUpload.buildFormData(files),
                credentials: "include",
            });
            const json = await response.json();
            if (response.ok && json['result'] > 0) {
                pending = {id: json.messageId, type: 'IMAGE', roomId};
                sendPending();
            }
            else {
                alert(json.message || "이미지 전송 실패");
            }
        } catch (error) {
            alert(error.message || "이미지를 전송하지 못했습니다. 다시 시도하여 주십시오.");
        } finally {
            preparing = false;
            input.value = '';
            input.disabled = false;
            imageButton.disabled = false;
        }
    }

    return {
        sendText, sendImages, acknowledge, rateLimited, checkReceipt, stopReceiptCheck, showStatus,
        hasPending: () => Boolean(pending),
    };
}
