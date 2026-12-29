(() => {
    const version = 'web-20261229';
    const get = id => document.getElementById(id);
    const section = get('call-history');
    const scope = get('call-scope');
    const status = get('call-history-status');
    const list = get('room-call-list');
    const refresh = get('call-refresh');
    const issue = get('chat-issue');
    const outcome = {DIALING:'발신 중', INVITED:'수신 중', ACTIVE:'통화 중', MISSED:'부재중', REJECTED:'거절',
        UNANSWERED:'응답 없음', CANCELED:'취소', ENDED:'종료', LEFT:'나감', DISCONNECTED:'연결 끊김', REJECT:'거절'};

    async function read(path) {
        const response = await fetch('/api/chat/' + path, {cache: 'no-store', redirect: 'error'});
        if (!response.ok) throw new Error();
        return response.json();
    }

    function entry(call, titles) {
        const row = document.createElement('div');
        const details = document.createElement('span');
        const parts = [new Date(call.startedAt).toLocaleString('ko-KR'), call.video ? '영상' : '음성',
            call.outgoing ? '발신' : '수신', outcome[call.outcome] || call.outcome];
        if (titles) parts.unshift(titles.get(call.roomId) || '이전 대화방');
        if (call.answeredAt && call.endedAt) parts.push(Math.max(0, Math.floor((call.endedAt - call.answeredAt) / 1000)) + '초');
        if (call.rttMs != null) parts.push('왕복 지연 ' + call.rttMs + 'ms');
        if (call.lossPercent != null) parts.push('손실 ' + call.lossPercent.toFixed(1) + '%');
        parts.push('복구 ' + call.recoveries + '회', '이어받기 ' + call.transfers + '회');
        details.textContent = parts.join(' · ');
        row.append(details);
        return row;
    }

    async function load() {
        if (refresh.disabled) return;
        refresh.disabled = scope.disabled = true;
        list.replaceChildren();
        status.textContent = '통화 기록을 불러오고 있어요.';
        try {
            const all = scope.value === 'all';
            const [calls, rooms] = await Promise.all([
                read('client/calls' + (all ? '' : '?roomId=' + encodeURIComponent(get('room').value))),
                all ? read('rooms').catch(() => null) : null
            ]);
            const titles = all && new Map((rooms?.list || []).map(room => [room.roomId, room.groupName || room.name]));
            list.replaceChildren(...calls.map(call => entry(call, titles)));
            status.textContent = calls.length ? '최근 통화 ' + calls.length + '건' : '통화 기록이 없어요.';
        } catch {
            status.textContent = '통화 기록을 불러오지 못했어요. 다시 시도해 주세요.';
        } finally { refresh.disabled = scope.disabled = false; }
    }
    section.ontoggle = () => { if (section.open) load(); };
    scope.onchange = refresh.onclick = load;
    get('chat-client-version').textContent = '웹 버전 ' + version;
    issue.onsubmit = async event => {
        event.preventDefault();
        const button = issue.querySelector('button');
        const result = get('chat-issue-status');
        if (button.disabled || !confirm('선택한 오류 유형과 웹 버전을 전송할까요?')) return;
        button.disabled = true;
        try {
            const response = await fetch('/api/chat/client/issue', {
                method:'POST', redirect:'error', headers:{'Content-Type':'application/json', 'X-Chat-Platform':'WEB'},
                body: JSON.stringify({category: issue.elements.category.value, version})
            });
            if (!response.ok) throw new Error();
            result.textContent = '오류를 보고했어요. 보고는 1분에 한 번 등록됩니다.';
        } catch {
            result.textContent = '오류를 보고하지 못했어요. 잠시 후 다시 시도해 주세요.';
        } finally { button.disabled = false; }
    };
})();
