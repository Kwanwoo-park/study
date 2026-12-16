document.addEventListener('click', async event => {
    const button = event.target.closest('[data-save-video]');
    if (!button || button.disabled) return;
    const id = button.dataset.saveVideo;
    const group = document.querySelectorAll('[data-save-video="' + id + '"]');
    const save = button.getAttribute('aria-pressed') !== 'true';
    group.forEach(item => item.disabled = true);
    try {
        const result = await fetch('/recommendation/' + id + '/save?saved=' + save, {
            method: 'POST',
            headers: {'X-XSRF-TOKEN': document.querySelector('meta[name="video-csrf"]').content}
        });
        if (!result.ok) throw new Error();
        group.forEach(item => {
            item.setAttribute('aria-pressed', String(save));
            item.textContent = save ? '저장 취소' : '나중에 보기';
        });
        if (!save && new URLSearchParams(location.search).get('saved') === 'true') {
            const url = new URL(location.href);
            if (url.searchParams.get('id') === id) url.searchParams.delete('id');
            window.location.href = url.href;
        }
    } catch {
        alert('영상 저장 상태를 변경하지 못했어요. 잠시 후 다시 시도해 주세요.');
    } finally {
        group.forEach(item => item.disabled = false);
    }
});
