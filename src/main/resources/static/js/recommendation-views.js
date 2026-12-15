(() => {
    const screen = document.querySelector('.video-screen[data-video-id]');
    const csrf = document.querySelector('meta[name="video-csrf"]')?.content;
    if (!screen || !csrf) return;

    const id = screen.dataset.videoId;
    let sent = false;

    async function recordView() {
        if (sent) return;
        sent = true;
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
    }

    function loadSdk(src, onload) {
        const script = document.createElement('script');
        script.src = src;
        if (onload) script.onload = onload;
        document.head.append(script);
    }

    const video = screen.querySelector('video');
    if (video) {
        video.addEventListener('playing', recordView, {once: true});
        if (video.played.length > 0) recordView();
        return;
    }

    const frame = screen.querySelector('iframe');
    if (!frame) return;
    if (screen.dataset.provider === 'YouTube') {
        window.onYouTubeIframeAPIReady = () => {
            const {Player, PlayerState} = window.YT;
            new Player(frame, {
                host: 'https://www.youtube-nocookie.com',
                events: {
                    onReady(event) {
                        if (event.target.getPlayerState() === PlayerState.PLAYING) recordView();
                    },
                    onStateChange(event) {
                        if (event.data === PlayerState.PLAYING) recordView();
                    },
                },
            });
        };
        if (window.YT?.Player) window.onYouTubeIframeAPIReady();
        else loadSdk('https://www.youtube.com/iframe_api');
    } else if (screen.dataset.provider === 'Vimeo') {
        loadSdk('https://player.vimeo.com/api/player.js', () => {
            const player = new window.Vimeo.Player(frame);
            player.on('playing', recordView);
            // Muted autoplay may have started before the SDK was ready.
            player.getPlayed().then(ranges => {
                if (ranges.length > 0) recordView();
            }).catch(() => {});
        });
    }
})();
