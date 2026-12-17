(() => {
    'use strict';
    const panel = document.querySelector('#panel');
    const feedback = document.querySelector('#feedback');
    const params = new URLSearchParams(location.search);
    const tabs = Array.from(document.querySelectorAll('[data-tab]'));
    let tab = tabs.some(b => b.dataset.tab === params.get('tab')) ? params.get('tab') : 'calendar';
    let selectedRoom = params.get('room');
    let month, day, today, folder = null, sequence = 0, saving = false;
    if (params.has('embedded')) document.querySelector('#home').hidden = true;

    function node(tag, text, cls) {
        const el = document.createElement(tag);
        if (text != null) el.textContent = text;
        if (cls) el.className = cls;
        return el;
    }
    function button(text, click, active) {
        const el = node('button', text);
        if (active != null) el.setAttribute('aria-pressed', String(active));
        el.onclick = click;
        return el;
    }
    function field(type, title, value = '') {
        const el = node('input');
        el.type = type;
        el.value = value;
        el.setAttribute('aria-label', title);
        el.placeholder = title;
        return el;
    }
    function line(...children) {
        const el = node('div', null, 'line');
        el.append(...children);
        return el;
    }
    function link(title, url) {
        const el = node('a', title);
        el.href = url;
        return el;
    }
    function card(title, subtitle, parent = panel) {
        const el = node('article');
        el.append(node('strong', title));
        if (subtitle) el.append(node('small', subtitle));
        parent.append(el);
        return el;
    }
    function empty(items, text) {
        if (!items.length) panel.append(node('p', text));
    }
    function stamp(value) { return value ? value.slice(0, 16).replace('T', ' ') : ''; }
    async function api(path, body) {
        const response = await fetch('/api/organizer' + path, {
            method: body ? 'POST' : 'GET', cache: 'no-store',
            headers: {'X-Study-Action': '1', 'Content-Type': 'application/json'},
            body: body && JSON.stringify(body)
        });
        if (!response.ok) {
            const data = await response.json().catch(() => ({}));
            throw new Error(response.status === 401 ? '다시 로그인해 주세요.' :
                data.message || '내용과 권한을 확인한 뒤 다시 시도해 주세요.');
        }
        if (!body) return response.json();
    }
    async function save(path, data = {}, message = '저장했습니다.') {
        if (saving) return;
        saving = true;
        panel.inert = true;
        feedback.textContent = '처리 중…';
        try {
            await api(path, data);
            await refresh(message);
        } catch (e) { feedback.textContent = e.message; }
        finally { saving = false; panel.inert = false; }
    }
    async function refresh(message = '') {
        const id = ++sequence;
        tabs.forEach(b => b.setAttribute('aria-pressed', String(b.dataset.tab === tab)));
        feedback.textContent = '불러오는 중…';
        panel.replaceChildren();
        try {
            const data = await api('');
            if (id !== sequence) return;
            today = data.today;
            month ||= today.slice(0, 7);
            day ||= today;
            if (tab === 'calendar') {
                const entries = await api('/calendar/' + month);
                if (id !== sequence) return;
                calendar(entries);
            } else if (tab === 'rooms') {
                const rows = await api('/rooms');
                if (id !== sequence) return;
                const current = rows.find(r => r.roomId === selectedRoom);
                const detail = current && await api('/rooms/' + encodeURIComponent(selectedRoom));
                if (id !== sequence) return;
                rooms(rows, current, detail, data.pending);
            } else if (tab === 'folders') {
                const marks = await api('/bookmarks');
                if (id !== sequence) return;
                bookmarks(marks);
            } else if (tab === 'quiet') {
                const from = field('time', '시작', data.quiet.start || '22:00');
                const to = field('time', '종료', data.quiet.end || '08:00');
                const item = card(data.quiet.start ? '방해 금지 사용 중' : '방해 금지 꺼짐',
                    '한국 시간 기준으로 채팅과 할 일 푸시를 쉬어갑니다. 채팅 관리에서 예외를 정할 수 있습니다. 음소거한 방은 계속 조용히 유지됩니다.');
                item.append(line('시작', from, '종료', to), line(
                    button('시간 적용', () => save('/quiet', {start:from.value, end:to.value})),
                    button('끄기', () => save('/quiet', {start:null, end:null}))));
            } else if (tab === 'reports') {
                empty(data.reports, '접수한 버그 신고가 없습니다.');
                data.reports.forEach(r => card(r.title, [r.state, stamp(r.updated), r.build && '수정 버전 ' + r.build].filter(Boolean).join(' · ')));
            } else {
                panel.append(node('p', '삭제한 메모는 30일 동안 보관합니다. 삭제 직전의 내용만 새 메모로 복원합니다.'));
                empty(data.trash, '휴지통이 비어 있습니다.');
                data.trash.forEach(m => {
                    const path = '/trash/' + m.id;
                    card(m.title || '제목 없는 메모', m.excerpt).append(node('p', stamp(m.expires) + '에 만료'), line(
                        button('복원', () => save(path + '/restore', {}, '내 메모에 복원했습니다.')),
                        button('영구 삭제', () => { if (confirm('다시 복원할 수 없습니다. 삭제할까요?')) save(path + '/erase', {}, '영구 삭제했습니다.'); })));
                });
            }
            feedback.textContent = message;
        } catch (e) {
            if (id !== sequence) return;
            feedback.textContent = e.message;
            panel.append(button('다시 시도', () => refresh()));
        }
    }

    function calendar(entries) {
        const [y, m] = month.split('-').map(Number);
        function move(offset) {
            month = new Date(Date.UTC(y, m - 1 + offset, 1)).toISOString().slice(0, 7);
            day = month + '-01';
            refresh();
        }
        const grid = node('div', null, 'month');
        grid.setAttribute('aria-label', '날짜별 일정');
        const details = node('section');
        panel.append(line(button('이전', () => move(-1)), node('strong', y + '년 ' + m + '월'),
            button('다음', () => move(1)), button('오늘', () => { day = today; month = today.slice(0, 7); refresh(); })),
            grid, details);
        function select(date) {
            day = date;
            grid.querySelectorAll('button').forEach(b => b.setAttribute('aria-pressed', String(b.dataset.day === day)));
            const list = entries.filter(e => e.day === day);
            details.replaceChildren(node('h2', day + ' · ' + list.length + '건'));
            if (!list.length) details.append(node('p', '등록된 일정이 없습니다.'));
            for (const entry of list) {
                const el = card(entry.title, entry.kind, details);
                if (entry.link) el.append(link('열기', entry.link));
            }
        }
        for (const name of '일월화수목금토') grid.append(node('small', name));
        for (let i = 0; i < new Date(Date.UTC(y, m - 1, 1)).getUTCDay(); i++) grid.append(node('span'));
        for (let i = 1; i <= new Date(Date.UTC(y, m, 0)).getUTCDate(); i++) {
            const date = month + '-' + String(i).padStart(2, '0');
            const count = entries.filter(e => e.day === date).length;
            const cell = button(i, () => select(date));
            cell.dataset.day = date;
            cell.setAttribute('aria-label', date + ', 일정 ' + count + '건');
            if (date === today) cell.setAttribute('aria-current', 'date');
            cell.append(node('small', count ? count + '건' : ''));
            grid.append(cell);
        }
        select(day);
    }

    function bookmarks(rows) {
        const folders = [...new Set(rows.map(row => row.folder || ''))];
        if (!folders.includes(folder)) folder = null;
        const filter = name => { folder = name; panel.replaceChildren(); bookmarks(rows); };
        const bar = line(button('전체', () => filter(null), folder == null));
        folders.forEach(name => bar.append(button(name || '미분류', () => filter(name), name === folder)));
        panel.append(bar);
        empty(rows, '저장한 게시글이 없습니다.');
        rows.filter(row => folder == null || (row.folder || '') === folder).forEach(row => {
            const target = field('text', '폴더명 · 비우면 미분류', row.folder || '');
            target.maxLength = 40;
            const item = card(row.author, row.text);
            item.append(link('게시글 열기', '/board/view?id=' + row.id),line(target,
                button('폴더 이동', () => save('/bookmarks/' + row.id, {folder:target.value.trim()}))));
        });
    }

    function rooms(rows, current, detail, pending) {
        function select(id) { selectedRoom = id; refresh(); }
        if (current) {
            const path = '/rooms/' + encodeURIComponent(current.roomId);
            panel.append(button('목록으로', () => select(null)));
            const item = card(current.name || '채팅방', current.notice && '공지 · ' + current.notice);
            item.append(line(...[['NORMAL','일반'],['PINNED','상단 고정'],['ARCHIVED','보관']].map(([placement, name]) =>
                button(name, () => save(path + '/settings', {placement}), current.placement === placement))));
            item.append(line(button('방해 금지 예외', () => save(path + '/settings', {bypassQuiet:!current.bypassQuiet}), current.bypassQuiet)));
            const selectMessage = node('select');
            selectMessage.setAttribute('aria-label', '공지할 메시지');
            detail.messages.forEach(m => selectMessage.append(new Option(m.text, m.id)));
            if (detail.messages.length) {
                item.append(node('h2','메시지 공지'), selectMessage, line(button('공지로 지정',
                    () => save(path + '/notice', {id:selectMessage.value}))));
            }
            item.append(line(button('옥상 놀이터에 초대', () => {
                if (confirm('이 채팅방에 옥상 놀이터 초대장을 보낼까요?')) save(path + '/invite', {}, '초대장을 보냈습니다.');
            })));
            if (current.notice) item.append(line(button('공지 해제', () => save(path + '/notice', {id:''}))));
            const text = node('textarea');
            text.placeholder = '예약할 내용 · 255자까지';
            text.maxLength = 255;
            const at = field('datetime-local', '예약 시각');
            const schedule = card('예약 메시지', '한국 시간 기준 · 1년 이내');
            schedule.append(text, line(at, button('예약', () => save(path + '/schedule', {body:text.value, at:at.value}, '예약했습니다.'))));
            for (const poll of detail.polls.filter(p => p.closed && detail.canConfirm.includes(p.id))) {
                const votes = Math.max(...poll.counts);
                if (!votes) continue;
                const pollCard = card(poll.title, '최다 득표 항목을 약속으로 확정하면 참여자에게 알림을 보냅니다.');
                const date = field('datetime-local', '약속 시각 · 한국 시간');
                pollCard.append(date);
                poll.options.forEach((option, index) => {
                    if (poll.counts[index] === votes) pollCard.append(line(button(option + ' · ' + votes + '표 확정', () => {
                        if (date.value && confirm(option + ' · ' + stamp(date.value) + '에 확정할까요?'))
                            save(path + '/meeting', {pollId:poll.id, option:index, at:date.value});
                        else if (!date.value) feedback.textContent = '약속 시각을 선택해 주세요.';
                    })));
                });
            }
        } else {
            empty(rows, '참여 중인 채팅방이 없습니다.');
            for (const row of rows) {
                const state = {NORMAL:'일반', PINNED:'고정', ARCHIVED:'보관'}[row.placement];
                card(row.name || '채팅방', state + (row.bypassQuiet ? ' · 방해 금지 예외' : '')).append(line(
                    link('열기', '/chat/chatRoom?roomId=' + encodeURIComponent(row.roomId)), button('관리', () => select(row.roomId))));
            }
        }
        for (const task of pending.filter(t => !current || t.roomId === current.roomId)) {
            const name = rows.find(r => r.roomId === task.roomId)?.name || '이전 채팅방';
            card(name + ' · ' + (task.failed ? '전송 실패' : stamp(task.at)), task.body).append(line(
                button(task.failed ? '삭제' : '예약 취소', () => save('/cancel/' + task.id, {}, '목록에서 지웠습니다.'))));
        }
    }
    tabs.forEach(b => b.onclick = () => { if (!saving) { tab = b.dataset.tab; selectedRoom = null; refresh(); } });
    refresh();
})();
