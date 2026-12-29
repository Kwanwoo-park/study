// Only keep unacknowledged edits when the writer opts in for this editor.
window.MemoDrafts = function (byId, snapshot, recover, status, date) {
    const owner = byId('app').dataset.owner;
    if (!/^[1-9]\d*$/.test(owner)) return;
    const prefix = 'study:memo-draft:' + owner + ':';
    const keep = byId('keep-draft');
    const list = byId('draft-list');
    let current;
    let timer;
    byId('draft-option').hidden = false;

    function read(key) {
        const raw = localStorage.getItem(key);
        if (!raw) return;
        let data;
        try { data = JSON.parse(raw); } catch { return; }
        if (!data || typeof data.title !== 'string' || typeof data.content !== 'string' ||
            data.title.length > 120 || data.content.length > 20000 || typeof data.pinned !== 'boolean' ||
            !['LAVENDER', 'MINT', 'AMBER', 'ROSE'].includes(data.color) || !Number.isFinite(data.time)) return;
        if (data.id === null) {
            if (typeof data.creationKey !== 'string' || !/^[\da-f-]{36}$/i.test(data.creationKey)) return;
        } else if (!Number.isSafeInteger(data.id) || data.id < 1 || !Number.isSafeInteger(data.version)) return;
        return {key, data, raw};
    }

    function render() {
        try {
            const drafts = Object.keys(localStorage)
                .filter(key => key.startsWith(prefix) && key !== current?.key)
                .map(read).filter(Boolean).sort((a, b) => b.data.time - a.data.time);
            byId('drafts').hidden = drafts.length === 0;
            byId('draft-count').textContent = '이 브라우저에 남긴 초안 ' + drafts.length + '개';
            list.replaceChildren();
            for (const entry of drafts) {
                const row = document.createElement('div');
                const open = document.createElement('button');
                open.type = 'button';
                open.textContent = (entry.data.title.trim() || '제목 없는 메모') + ' · ' + date(entry.data.time);
                open.addEventListener('click', () => recover(entry));
                const remove = document.createElement('button');
                remove.type = 'button';
                remove.className = 'memo-tool-button memo-danger';
                remove.textContent = '초안 삭제';
                remove.addEventListener('click', () => {
                    if (window.confirm('이 브라우저에 남겨 둔 초안만 삭제할까요?')) erase(entry);
                    render();
                });
                row.append(open, remove);
                list.append(row);
            }
        } catch {
            status('이 브라우저에서 기기 초안을 열 수 없어요.', true);
        }
    }

    function erase(entry) {
        try {
            if (entry && localStorage.getItem(entry.key) === entry.raw) localStorage.removeItem(entry.key);
            return true;
        } catch {
            status('기기 초안을 지우지 못했어요. 브라우저 저장소 설정을 확인해 주세요.', true);
            return false;
        }
    }

    function sync() {
        clearTimeout(timer);
        if (!keep.checked) return false;
        const data = snapshot();
        if (!data) {
            if (erase(current)) current = null;
            return false;
        }
        try {
            // Two tabs may resume the same backup. Never overwrite the other tab's newer edits.
            const key = current && localStorage.getItem(current.key) === current.raw
                ? current.key : prefix + crypto.randomUUID();
            const raw = JSON.stringify({...data, time: Date.now()});
            localStorage.setItem(key, raw);
            current = {key, raw};
            return true;
        } catch {
            status('기기 초안을 보관하지 못했어요. 이동하기 전에 내용을 복사해 주세요.', true);
            return false;
        }
    }

    function select(entry) {
        clearTimeout(timer);
        current = entry;
        keep.checked = Boolean(entry);
        render();
    }

    keep.addEventListener('change', () => {
        if (keep.checked) {
            keep.checked = window.confirm('서버에 저장되지 않은 내용을 이 브라우저에 남길까요? 공용 기기에서는 사용하지 마세요.');
            if (keep.checked) sync();
        } else if (erase(current)) current = null;
        else keep.checked = true;
    });
    window.addEventListener('storage', event => {
        if (!event.key || event.key.startsWith(prefix)) render();
    });
    window.addEventListener('pagehide', sync);
    render();
    return {
        select, sync,
        changed() {
            clearTimeout(timer);
            if (keep.checked) timer = setTimeout(sync, 250);
        },
        discard() { erase(current); select(); }
    };
};
