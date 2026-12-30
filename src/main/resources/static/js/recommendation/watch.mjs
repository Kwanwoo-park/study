export function bindVideoActions({document, location, StudyClient, alert}) {
    const csrf = document.querySelector('meta[name="video-csrf"]')?.content;
    if (!csrf) return;

    function post(id, action, keepalive = false) {
        return StudyClient.request('/recommendation/' + encodeURIComponent(id) + '/' + action, {
            method: 'POST', headers: {'X-XSRF-TOKEN': csrf}, credentials: 'same-origin', keepalive
        });
    }

    document.addEventListener('click', async event => {
        const button = event.target.closest('[data-save-video]');
        if (!button || button.disabled) return;
        const id = button.dataset.saveVideo;
        const group = document.querySelectorAll('[data-save-video="' + id + '"]');
        const save = button.getAttribute('aria-pressed') !== 'true';
        group.forEach(item => item.disabled = true);
        try {
            const result = await post(id, 'save?saved=' + save);
            if (!result.ok) throw new Error();
            group.forEach(item => {
                item.setAttribute('aria-pressed', String(save));
                item.textContent = save ? '저장 취소' : '나중에 보기';
            });
            if (!save && new URLSearchParams(location.search).get('saved') === 'true') {
                const url = new URL(location.href);
                if (url.searchParams.get('id') === id) url.searchParams.delete('id');
                location.href = url.href;
            }
        } catch {
            alert('영상 저장 상태를 변경하지 못했어요. 잠시 후 다시 시도해 주세요.');
        } finally {
            group.forEach(item => item.disabled = false);
        }
    });

    const screen = document.querySelector('.video-screen[data-video-id]');
    if (!screen) return;
    const id = screen.dataset.videoId;
    screen.addEventListener('video-playing', async () => {
        try {
            const response = await post(id, 'view', true);
            if (response.status !== 200) return;
            const count = await response.json();
            if (!Number.isSafeInteger(count) || count < 0) return;
            for (const label of document.querySelectorAll('[data-views="' + id + '"]')) {
                label.textContent = '조회수 ' + count.toLocaleString('ko-KR') + '회';
            }
        } catch {
            // Playback remains available even if the counter cannot be updated.
        }
    }, {once: true});
}

if (typeof window !== 'undefined') bindVideoActions(window);
