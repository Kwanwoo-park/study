(() => {
    const screen = document.querySelector('.video-screen[data-video-id]');
    const csrf = document.querySelector('meta[name="video-csrf"]')?.content;
    if (!screen || !csrf) return;

    const id = screen.dataset.videoId;
    screen.addEventListener('video-playing', async () => {
        try {
            const response = await fetch('/recommendation/' + id + '/view', {
                method: 'POST',
                headers: {'X-XSRF-TOKEN': csrf},
                credentials: 'same-origin',
                keepalive: true,
            });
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
})();
