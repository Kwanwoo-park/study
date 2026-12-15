function createRingtone({frequency, volume, duration, interval, vibration}) {
    let context = null;
    let timer = null;

    function playTone(audio) {
        // A previous call can finish resuming after the user has already hung up.
        if (audio !== context) return;

        const tone = audio.createOscillator();
        const gain = audio.createGain();
        const now = audio.currentTime;
        tone.frequency.value = frequency;
        gain.gain.setValueAtTime(0.0001, now);
        gain.gain.exponentialRampToValueAtTime(volume, now + 0.03);
        gain.gain.exponentialRampToValueAtTime(0.0001, now + duration - 0.05);
        tone.connect(gain).connect(audio.destination);
        tone.start();
        tone.stop(now + duration);
    }

    function start() {
        stop();
        navigator.vibrate?.(vibration);
        const Audio = window.AudioContext || window.webkitAudioContext;
        if (!Audio) return;

        try {
            const audio = new Audio();
            context = audio;
            audio.resume().then(() => playTone(audio)).catch(() => {});
            timer = window.setInterval(() => playTone(audio), interval);
        } catch {
            closeAudio();
        }
    }

    function closeAudio() {
        window.clearInterval(timer);
        timer = null;
        context?.close().catch(() => {});
        context = null;
    }

    function stop() {
        closeAudio();
        navigator.vibrate?.(0);
    }

    return {start, stop};
}
