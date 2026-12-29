(() => {
    const screen = document.querySelector('.video-screen');
    const url = document.querySelector('#video-url');
    const field = document.querySelector('#video-duration');
    const missing = [...document.querySelectorAll('time[data-duration][hidden]')];
    const cacheKey = key => 'recommendation:duration:' + key;

    function clock(seconds) {
        const pad = n => String(n).padStart(2, '0');
        const minutes = Math.floor(seconds / 60);
        const prefix = minutes < 60 ? minutes : Math.floor(minutes / 60) + ':' + pad(minutes % 60);
        return prefix + ':' + pad(seconds % 60);
    }

    function show(label, seconds) {
        const text = clock(seconds);
        label.textContent = text;
        label.dateTime = 'PT' + seconds + 'S';
        label.setAttribute('aria-label', '영상 길이 ' + text);
        label.hidden = false;
    }

    // Never replace a saved duration with a value reported by a browser.
    function restore() {
        for (const label of missing) {
            let seconds;
            try {
                seconds = Number(sessionStorage.getItem(cacheKey(label.dataset.duration)));
            } catch {
                return;
            }
            if (Number.isInteger(seconds) && seconds > 0 && seconds < 3600000) show(label, seconds);
        }
    }
    restore();
    window.addEventListener('pageshow', restore);

    if (field && url) {
        let previous = url.value.trim();
        url.addEventListener('input', () => {
            const current = url.value.trim();
            if (previous && previous !== current) field.value = '';
            previous = current;
        });
    }
    function remember(key, value) {
        if (!Number.isFinite(value) || value <= 0) return;
        const seconds = Math.max(1, Math.round(value));
        if (seconds >= 3600000) return;
        for (const label of missing) {
            if (label.dataset.duration === key) show(label, seconds);
        }
        if (field && !field.value && key === screen?.dataset.source && url.value === url.defaultValue) {
            field.value = clock(seconds);
        }
        try {
            sessionStorage.setItem(cacheKey(key), String(seconds));
        } catch {
            // The current screen still works when storage is disabled.
        }
    }

    // Look up only visible, unlabelled covers. Never start playback for a card.
    async function readCover(cover) {
        const label = cover.querySelector('time[data-duration]');
        if (!label?.hidden || label.dataset.duration === screen?.dataset.source) return;
        const key = label.dataset.duration;
        const source = cover.dataset.metadataUrl;
        if (cover.dataset.provider === 'Vimeo') {
            try {
                const response = await fetch('https://vimeo.com/api/oembed.json?url=' + encodeURIComponent(source), {
                    credentials: 'omit', referrerPolicy: 'no-referrer',
                });
                if (response.ok) remember(key, (await response.json()).duration);
            } catch {
                // Private videos may only expose metadata in the player.
            }
            return;
        }
        const probe = document.createElement('video');
        probe.preload = 'metadata';
        const timeout = setTimeout(release, 8000);
        function release() {
            clearTimeout(timeout);
            probe.onloadedmetadata = probe.onerror = null;
            probe.removeAttribute('src');
            probe.load();
        }
        probe.onloadedmetadata = () => {
            remember(key, probe.duration);
            release();
        };
        probe.onerror = release;
        probe.src = source;
    }

    if (window.IntersectionObserver && !window.navigator.connection?.saveData) {
        const observer = new IntersectionObserver(entries => {
            for (const {target, isIntersecting} of entries) {
                if (!isIntersecting) continue;
                observer.unobserve(target);
                readCover(target);
            }
        });
        document.querySelectorAll('.video-cover[data-metadata-url]').forEach(cover => observer.observe(cover));
    }
    if (!screen) return;

    function duration(value) {
        if (screen.dataset.source) remember(screen.dataset.source, value);
    }

    function playing() {
        screen.dispatchEvent(new Event('video-playing'));
    }

    function stop(state) {
        if (window.studyVideo) screen.dispatchEvent(new CustomEvent('video-stop', {detail:state}));
    }

    function loadSdk(src, onload) {
        const script = document.createElement('script');
        script.src = src;
        if (onload) script.onload = onload;
        document.head.append(script);
    }

    const video = screen.querySelector('video');
    if (video) {
        video.addEventListener('playing', playing, {once: true});
        video.addEventListener('pause', () => stop(video.ended ? 'ended' : 'paused'));
        video.addEventListener('ended', () => stop('ended'));
        const attach = () => window.studyVideo?.attach({
            time: () => video.currentTime, length: () => video.duration,
            seek: at => { video.currentTime = at; }, playing: () => !video.paused && !video.ended && video.readyState >= 3,
            play: () => video.play(), pause: () => video.pause()
        });
        if (video.readyState) attach();
        else video.addEventListener('loadedmetadata', attach, {once:true});
        if (video.played.length > 0) playing();
        const read = () => duration(video.duration);
        video.addEventListener('loadedmetadata', read);
        video.addEventListener('durationchange', read);
        read();
        return;
    }

    const frame = screen.querySelector('iframe');
    if (!frame) return;
    if (screen.dataset.provider === 'YouTube') {
        window.onYouTubeIframeAPIReady = () => {
            const {Player, PlayerState} = window.YT;
            function update({target, data}) {
                if (data === 0 || data === 2) stop(data === 0 ? 'ended' : 'paused');
                if ((data ?? target.getPlayerState()) === PlayerState.PLAYING) playing();
                if (!target.getVideoData?.().isLive) duration(target.getDuration());
            }
            new Player(frame, {
                host: 'https://www.youtube-nocookie.com',
                events: {onReady(event) {
                    update(event);
                    const p = event.target;
                    window.studyVideo?.attach({time:()=>p.getCurrentTime(),length:()=>p.getDuration(),
                        playing:()=>p.getPlayerState() === PlayerState.PLAYING,seek:at=>p.seekTo(at,true),
                        play:()=>p.playVideo(),pause:()=>p.pauseVideo()});
                }, onStateChange: update, onError: () => window.studyVideo?.failed?.()},
            });
        };
        if (window.YT?.Player) window.onYouTubeIframeAPIReady();
        else loadSdk('https://www.youtube.com/iframe_api');
    } else if (screen.dataset.provider === 'Vimeo') {
        loadSdk('https://player.vimeo.com/api/player.js', () => {
            const player = new window.Vimeo.Player(frame);
            let time=0, total=0, active=false, buffering=false;
            player.on('bufferstart', () => { buffering=true; });
            player.on('bufferend', () => { buffering=false; });
            player.on('playing', () => { active=true; playing(); });
            player.on('timeupdate', event => { time=event.seconds; total=event.duration; });
            for (const state of ['pause','ended']) player.on(state, () => { active=false; stop(state); });
            window.studyVideo?.attach({time:()=>time,length:()=>total,playing:()=>active && !buffering,seek:at=>player.setCurrentTime(at).catch(()=>{}),
                play:()=>player.play().catch(()=>{}),pause:()=>player.pause().catch(()=>{})});
            player.getDuration().then(value => { total=value; duration(value); }).catch(() => window.studyVideo?.failed?.());
            player.on('error', () => window.studyVideo?.failed?.());
            // Muted autoplay may have started before the SDK was ready.
            player.getPlayed().then(ranges => {
                if (ranges.length > 0) { playing(); player.getPaused?.().then(paused=>active=!paused); }
            }).catch(() => {});
        });
    }
})();
