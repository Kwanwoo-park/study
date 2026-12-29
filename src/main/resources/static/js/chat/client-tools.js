(() => {
    const get = id => document.getElementById(id);
    const room = get('room').value;
    const base = '/api/chat/rooms/' + encodeURIComponent(room);
    const input = get('chat');
    const chunk = 1024 * 1024;

    const wait = ms => new Promise(resolve => setTimeout(resolve, ms));
    async function request(path, method = 'GET', data, retries = 0) {
        const binary = data instanceof Blob;
        const response = await fetch(path, {
            method, cache: 'no-store', redirect: 'error',
            headers: data == null ? {} : {'Content-Type': binary ? 'application/octet-stream' : 'application/json'},
            body: binary ? data : JSON.stringify(data)
        });
        if (response.status === 429 && retries > 0) {
            const seconds = Number(response.headers.get('Retry-After')) || 1;
            if (seconds > 0 && seconds <= 10) {
                await wait(seconds * 1000);
                return request(path, method, data, retries - 1);
            }
        }
        if (!response.ok) {
            const problem = await response.json().catch(() => ({}));
            const fallback = {404: '파일 또는 채팅방을 찾을 수 없어요.', 409: '다른 기기에서 변경했어요. 새로고침해 주세요.',
                413: '보관 용량을 초과했어요.', 415: '지원하지 않는 파일 형식입니다.', 429: '잠시 후 다시 시도해 주세요.'};
            throw new Error(problem.message || fallback[response.status] || '요청을 처리할 수 없어요.');
        }
        if (response.status === 204 || response.headers.get('content-length') === '0') return;
        if (response.headers.get('content-type')?.includes('application/octet-stream')) return response.blob();
        if (response.headers.get('content-type')?.includes('json')) return response.json();
    }

    function actionButton(action, run) {
        const button = document.createElement('button');
        button.className = 'btn btn-sm btn-outline-primary';
        button.type = 'button';
        button.textContent = action;
        button.onclick = async () => {
            button.disabled = true;
            try { await run(); } finally { button.disabled = false; }
        };
        return button;
    }

    function row(label, action, run) {
        const line = document.createElement('div');
        const name = document.createElement('span');
        name.textContent = label;
        line.append(name);
        if (action) line.append(actionButton(action, run));
        return line;
    }

    const file = get('room-file');
    const upload = get('room-upload');
    const fileStatus = get('room-files-status');
    let pending = null;
    let transferring = false;
    let listing = 0;
    file.onchange = () => {
        const selected = file.files[0];
        pending = null;
        upload.textContent = '전송';
        fileStatus.textContent = '';
        if (selected) {
            if (!selected.size || selected.size > 100 * chunk) fileStatus.textContent = '빈 파일이나 100MB를 넘는 파일은 보낼 수 없어요.';
            else pending = {id: crypto.randomUUID(), file: selected};
        }
        upload.disabled = !pending;
    };

    async function transfer(run) {
        if (transferring) return;
        transferring = file.disabled = upload.disabled = true;
        try { await run(); }
        catch (error) { fileStatus.textContent = error.message; }
        finally {
            transferring = file.disabled = false;
            upload.disabled = !pending;
        }
    }
    function progress(verb, offset, size) {
        fileStatus.textContent = verb + ' · ' + Math.floor(100 * offset / size) + '%';
    }
    upload.onclick = () => transfer(async () => {
        const {id, file: source} = pending;
        const {name, size} = source;
        upload.textContent = '다시 시도';
        progress('전송 준비', 0, size);
        const path = base + '/files';
        let item = await request(path, 'POST', {id, name, size});
        while (!item.ready) {
            const offset = item.offset;
            const part = source.slice(offset, offset + chunk);
            if (offset > 0) await wait(100);
            item = await request(path + '/' + id + '?offset=' + offset, 'PUT', part, 2);
            if (!part.size || item.offset !== offset + part.size) throw new Error('파일 전송 위치를 확인할 수 없어요.');
            progress('전송 중', item.offset, size);
        }
        pending = null;
        file.value = '';
        upload.textContent = '전송';
        fileStatus.textContent = '전송했어요.';
        await files();
    });

    async function download(item) {
        const parts = [];
        for (let offset = 0; offset < item.size;) {
            if (offset > 0) await wait(100);
            const part = await request(base + '/files/' + encodeURIComponent(item.id) + '?offset=' + offset, 'GET', undefined, 2);
            if (!(part instanceof Blob) || !part.size || offset + part.size > item.size) throw new Error('파일을 다시 확인해 주세요.');
            parts.push(part);
            offset += part.size;
            progress('다운로드', offset, item.size);
        }
        const link = document.createElement('a');
        link.href = URL.createObjectURL(new Blob(parts, {type: 'application/octet-stream'}));
        link.download = item.name;
        link.click();
        setTimeout(() => URL.revokeObjectURL(link.href), 60000);
        fileStatus.textContent = '다운로드를 시작했어요.';
    }
    async function files() {
        const ticket = ++listing;
        const list = get('room-file-list');
        try {
            const items = await request(base + '/files');
            if (ticket !== listing) return;
            list.replaceChildren(...items.map(item => row(item.name + ' · ' + Math.ceil(item.size / 1024).toLocaleString() +
                'KB · ' + new Date(item.expiresAt).toLocaleDateString('ko-KR') + ' 만료', '받기', () => transfer(() => download(item)))));
            if (!items.length) list.textContent = '보관 중인 파일이 없어요.';
        } catch (error) { if (ticket === listing) list.textContent = error.message; }
    }
    get('room-files-refresh').onclick = files;

    const draftStatus = get('room-draft-status');
    let draft, saving = false;
    function draftButtons() {
        get('draft-save').disabled = saving || !draft || !input.value.trim() || input.disabled;
        get('draft-restore').disabled = saving || !draft?.content || input.disabled;
        get('draft-delete').disabled = saving || !draft?.content;
        get('draft-load').disabled = saving;
    }
    async function updateDraft(content) {
        if (saving) return;
        const write = typeof content === 'string';
        if (write && !draft) return;
        saving = true;
        draftButtons();
        draftStatus.textContent = '';
        try {
            draft = await (write ? request(base + '/draft', 'PUT', {content, revision: draft.revision})
                : request(base + '/draft'));
            get('room-draft-preview').textContent = draft.content || '저장한 초안이 없어요.';
            if (write) draftStatus.textContent = content ? '저장했어요.' : '초안을 삭제했어요.';
        } catch (error) {
            draft = null;
            get('room-draft-preview').textContent = '';
            draftStatus.textContent = error.message;
        } finally {
            saving = false;
            draftButtons();
        }
    }
    get('draft-load').onclick = () => updateDraft();
    get('draft-save').onclick = () => {
        if (!draft.content || draft.content === input.value || confirm('기존 초안을 지금 입력한 내용으로 바꿀까요?')) updateDraft(input.value);
    };
    get('draft-delete').onclick = () => { if (confirm('서버에 저장한 내 초안을 삭제할까요?')) updateDraft(''); };
    get('draft-restore').onclick = () => {
        if (input.value && input.value !== draft.content && !confirm('지금 입력 중인 내용을 초안으로 바꿀까요?')) return;
        input.value = draft.content;
        get('chat-details-close').click();
        input.focus();
    };

    const callsStatus = get('room-calls-status');
    function join(call, listenOnly = false) {
        const client = window.audioCallClient;
        if (!client || client.busy(call.id)) {
            callsStatus.textContent = '현재 통화를 마친 뒤 참여해 주세요.';
            return;
        }
        if (call.takeover && !confirm('다른 기기에서 통화를 종료하고 이 브라우저로 이어받을까요?')) return;
        get('chat-details-close').click();
        return client.join(call, listenOnly);
    }
    async function calls() {
        const live = get('room-live-calls');
        const refresh = get('room-calls-refresh');
        if (refresh.disabled) return;
        refresh.disabled = true;
        live.replaceChildren();
        callsStatus.textContent = '통화 정보를 확인하고 있어요.';
        try {
            const active = await request(base + '/active-call');
            for (const call of active) {
                const line = row((call.video ? '영상' : '음성') + ' · ' + call.joined.join(', '),
                    call.takeover ? '이어받기' : '참여', () => join(call));
                line.append(actionButton('듣기만', () => join(call, true)));
                live.append(line);
            }
            if (!active.length) live.textContent = '진행 중인 통화가 없어요.';
            callsStatus.textContent = '';
        } catch (error) { callsStatus.textContent = error.message; }
        finally { refresh.disabled = false; }
    }
    get('room-calls-refresh').onclick = calls;
    for (const [name, load] of [['files', files], ['draft', updateDraft], ['calls', calls]]) {
        const section = get('room-' + name);
        section.ontoggle = () => { if (section.open) load(); };
    }

    let lastTyping = 0, clearHint, onlineTimer;
    input.addEventListener('input', event => {
        draftButtons();
        if (!event.isTrusted || !input.value.trim() || Date.now() - lastTyping < 2200) return;
        lastTyping = Date.now();
        request(base + '/typing', 'POST').catch(() => {});
    });
    function showHint(text) {
        if (document.hidden) return;
        const hint = get('chat-typing');
        hint.textContent = text;
        hint.hidden = false;
        clearTimeout(clearHint);
        clearHint = setTimeout(() => { hint.hidden = true; }, 3500);
    }

    let observer, checkpoint, cursor, syncing = false, syncAgain = false, retry, syncTimer;
    function observeChanges(callback) {
        observer = callback;
        scheduleSync();
        // Start before loading history. A failed initial request requires a fresh snapshot.
        checkpoint = request('/api/chat/sync').then(page => { cursor = page.nextCursor; }).catch(() => {});
    }
    function dispatch(event, replay) {
        if (event.roomId !== room) return;
        if (event.action === 'CALL_TAKEN') window.audioCallClient?.taken(event.id);
        if (event.action === 'DRAFT' && !saving && get('room-draft').open) {
            request(base + '/draft').then(latest => {
                if (draft && latest.revision > draft.revision)
                    draftStatus.textContent = '다른 기기에서 초안이 변경됐어요. 새로고침해 주세요.';
            }).catch(() => {});
        }
        if (event.action === 'TYPING' && !event.mine) showHint((event.actor || '상대방') + '님이 입력 중…');
        if (event.action === 'READ' && !event.mine) showHint((event.actor || '상대방') + '님이 읽었습니다.');
        if (event.action === 'REACTION' && !event.mine) showHint('메시지 반응이 변경됐습니다.');
        return observer?.(event, replay);
    }
    async function sync() {
        if (!observer) return;
        if (syncing) { syncAgain = true; return; }
        syncing = true;
        clearTimeout(retry);
        try {
            await checkpoint;
            do {
                syncAgain = false;
                const page = await request('/api/chat/sync' + (cursor == null ? '' : '?cursor=' + cursor));
                if (cursor == null || page.reset) await observer({action: 'RESET'}, true);
                else for (const event of page.events) await dispatch(event, true);
                cursor = page.nextCursor;
                if (page.hasMore) syncAgain = true;
            } while (syncAgain);
        } catch {
            if (!document.hidden) retry = setTimeout(sync, 5000);
        } finally { syncing = false; }
    }
    function connect(socket) {
        socket.subscribe('/user/queue/chat-events', frame => {
            const event = JSON.parse(frame.body);
            // Revisions are per account, including changes in rooms we do not display.
            if (event.cursor > 0 && observer) {
                if (event.cursor <= cursor) return;
                if (syncing || event.cursor !== cursor + 1) {
                    if (event.action === 'HIDDEN') dispatch(event, false);
                    sync();
                    return;
                }
                cursor = event.cursor;
            }
            dispatch(event, false);
        });
        sync();
    }
    function stopSyncTimer() {
        clearTimeout(retry);
        clearInterval(syncTimer);
    }
    function scheduleSync() {
        stopSyncTimer();
        // A lost final change creates no gap for the socket to detect.
        if (observer && !document.hidden) syncTimer = setInterval(sync, 45000);
    }
    function resumeSync() {
        scheduleSync();
        if (!document.hidden) sync();
    }
    document.addEventListener('visibilitychange', resumeSync);
    window.addEventListener('pageshow', event => { if (event.persisted) resumeSync(); });
    window.addEventListener('pagehide', stopSyncTimer);
    async function online() {
        const label = get('room-online');
        if (document.hidden) return;
        try {
            const names = await request(base + '/online');
            label.textContent = names.length ? '온라인 · ' + names.join(', ') : '온라인 상태를 공개한 참여자가 없어요.';
            label.hidden = false;
        } catch { label.hidden = true; }
    }
    function close() {
        clearInterval(onlineTimer);
        for (const tool of document.querySelectorAll('details[name="room-tool"]')) tool.open = false;
    }
    window.addEventListener('pagehide', close);
    window.chatRoomTools = {
        connect, close, observeChanges,
        refresh() {
            clearInterval(onlineTimer);
            online();
            onlineTimer = setInterval(online, 30000);
        }
    };
})();
