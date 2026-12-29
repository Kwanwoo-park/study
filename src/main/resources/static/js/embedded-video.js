// The native clients poll a small playback snapshot. There is no account or native JS interface here.
(() => {
    const screen = document.querySelector('.video-screen');
    const params = new URLSearchParams(location.hash.slice(1));
    const youtube = params.get('yt');
    const vimeo = params.get('vimeo');
    const start = Number(params.get('at'));
    let player, started = false, ended = false, failed = false;
    window.readPlayback = () => 'error';
    if (!Number.isInteger(start) || start < 0 || start >= 3600000) return;
    const frame = document.createElement('iframe');
    if (youtube && /^[a-zA-Z0-9_-]{11}$/.test(youtube)) {
        screen.dataset.provider = 'YouTube';
        frame.src = 'https://www.youtube-nocookie.com/embed/' + youtube +
            '?playsinline=1&rel=0&enablejsapi=1&start=' + start + '&origin=' + encodeURIComponent(location.origin);
    } else if (vimeo && /^[1-9][0-9]{0,11}(\/[a-zA-Z0-9]{6,64})?$/.test(vimeo)) {
        screen.dataset.provider = 'Vimeo';
        const [id, hash] = vimeo.split('/');
        frame.src = 'https://player.vimeo.com/video/' + id + '?dnt=1' + (hash ? '&h=' + hash : '') + '#t=' + start + 's';
    } else return;
    frame.title = screen.dataset.provider + ' 동영상';
    frame.allow = 'autoplay; encrypted-media; picture-in-picture; fullscreen';
    frame.allowFullscreen = true;
    screen.append(frame);
    window.studyVideo = {
        attach(value) { player = value; },
        failed() { failed = true; },
    };
    screen.addEventListener('video-playing', () => { started = true; ended = false; });
    screen.addEventListener('video-stop', event => { ended = event.detail === 'ended'; });
    window.readPlayback = (seconds, play, host = false) => {
        if (failed) return 'error';
        if (!player) return 'waiting';
        const time = Math.max(0, Math.floor(player.time() || 0));
        const duration = Math.round(player.length() || 0);
        if (player.playing()) started = true;
        if (seconds >= 0 && duration > 0) {
            const position = Math.min(seconds, duration);
            if (Math.abs(position - time) > (host ? 0 : 2)) {
                ended = false;
                player.seek(position);
                if (!play) player.pause();
            }
            if (play && !player.playing() && position < duration && !ended) player.play();
            if (!play && player.playing()) player.pause();
        }
        return [time, duration, ended ? 'ended' : player.playing() ? 'started' : started ? 'paused' : 'ready'].join(',');
    };
})();
