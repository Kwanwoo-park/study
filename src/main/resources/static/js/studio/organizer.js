// The workspace owns navigation. These panels also use the API shared with the mobile clients.
window.createStudioOrganizer = function ({render, roomTabs, chatLink}) {
    const {el, row, panel, button, caption, field, select, dialog, notify} = Study;
    const link = (text, href) => el('a', {href, class:'studio-btn'}, text);
    const title = text => el('h2', {}, text);
    const stamp = value => value?.slice(0, 16).replace('T', ' ') || '';
    let folder = null;

    async function organizer(path, body) {
        const response = await fetch('/api/organizer' + path, {
            method: body ? 'POST' : 'GET', cache:'no-store',
            headers: {'X-Study-Action':'1', 'Content-Type':'application/json'},
            body: body && JSON.stringify(body)
        });
        if (!response.ok) {
            const error = await response.json().catch(() => null);
            throw Error(response.status === 401 ? '다시 로그인해 주세요.' :
                error?.message || '내용과 권한을 확인한 뒤 다시 시도해 주세요.');
        }
        if (!body) return response.json();
    }

    async function save(path, body = {}, message = '저장했어요.') {
        await organizer(path, body);
        notify(message);
        await render();
    }

    async function folders() {
        const posts = await organizer('/bookmarks');
        const names = [...new Set(posts.map(post => post.folder || ''))];
        if (!names.includes(folder)) folder = null;
        const picker = select('저장 폴더', [['all', '전체 폴더'], ...names.map((name, i) => [i, name || '미분류'])],
            folder === null ? 'all' : names.indexOf(folder));
        const list = el('div');
        const count = caption('');
        function move(post) {
            const input = field('폴더 이름', {value:post.folder || '', maxlength:40});
            const popup = dialog('저장 폴더 변경', caption('새 폴더 이름을 입력할 수 있어요. 비워 두면 미분류로 이동해요.'),
                input, button('이동', async () => {
                    await organizer('/bookmarks/' + post.id, {folder:input.value.trim()});
                    popup.close();
                    notify('저장 폴더를 변경했어요.');
                    await render();
                }, 'primary'));
            input.focus();
        }
        function card(post) {
            return el('article', {class:'studio-item'},
                el('a', {class:'shelf-post', href:'/board/view?id=' + post.id},
                    el('strong', {}, post.author), el('span', {}, post.text || '원문 보기')),
                row(caption(post.folder || '미분류'), el('span', {class:'studio-spacer'}),
                    button('폴더 이동', () => move(post)),
                    button('저장 취소', async () => {
                        const response = await fetch('/api/board/bookmarks/' + post.id, {method:'DELETE'});
                        const result = await response.json().catch(() => null);
                        if (!response.ok || result?.saved !== false) throw Error(result?.message || '저장을 취소하지 못했어요.');
                        await render();
                    })));
        }
        function show() {
            const items = posts.filter(post => folder === null || (post.folder || '') === folder);
            count.textContent = items.length + '개';
            list.replaceChildren(...items.map(card));
            if (!items.length) list.append(caption('게시글에서 저장을 누르면 여기에 모여요.'));
        }
        picker.onchange = () => { folder = names[picker.value] ?? null; show(); };
        show();
        return [panel(row(title('저장한 글'), count, picker, link('사진과 함께 보기', '/board/bookmarks')), list)];
    }

    async function trash() {
        const {trash} = await organizer('');
        return [panel(row(title('메모 휴지통'), link('메모 목록', '#notes')),
            caption('삭제한 메모는 30일 동안 보관해요. 복원하면 새 메모가 만들어져요.'),
            !trash.length && el('p', {}, '휴지통이 비어 있어요.'),
            ...trash.map(m => el('article', {class:'studio-item'}, el('strong', {}, m.title || '제목 없는 메모'),
                el('p', {}, m.excerpt), caption(stamp(m.expires) + '에 만료'),
                row(button('복원', () => save('/trash/' + m.id + '/restore', {}, '내 메모에 복원했어요.')),
                    button('영구 삭제', () => {
                        if (confirm('다시 복원할 수 없습니다. 삭제할까요?'))
                            return save('/trash/' + m.id + '/erase', {}, '영구 삭제했어요.');
                    }, 'danger')))))];
    }

    async function quiet() {
        const {quiet} = await organizer('');
        const start = field('시작 시각', {type:'time', value:quiet.start || '22:00'});
        const end = field('종료 시각', {type:'time', value:quiet.end || '08:00'});
        return [panel(title('방해 금지 · ' + (quiet.start ? '사용 중' : '꺼짐')),
            caption('한국 시간 기준으로 채팅과 할 일 푸시를 쉬어갑니다. 음소거한 방은 예외로 지정해도 계속 조용히 유지됩니다.'),
            row('시작', start, '종료', end),
            row(button('시간 적용', () => save('/quiet', {start:start.value, end:end.value}), 'primary'),
                quiet.start && button('끄기', () => save('/quiet', {start:null, end:null})),
                link('채팅방 예외 설정', chatLink())))];
    }

    async function reports() {
        const {reports} = await organizer('');
        return [panel(row(title('내 버그 신고'), link('버그 신고', '/bug-report')),
            !reports.length && caption('접수한 버그 신고가 없어요.'),
            ...reports.map(r => el('div', {class:'studio-item'}, el('strong', {}, r.title),
                row(r.state, caption(stamp(r.updated)), r.build && '수정 버전 ' + r.build))))];
    }

    const placements = {NORMAL:'일반', PINNED:'상단 고정', ARCHIVED:'보관'};
    function preferences(room, detail) {
        const path = '/rooms/' + encodeURIComponent(room.roomId);
        const group = (text, ...children) => el('details', {class:'room-options'}, el('summary', {}, text), ...children);
        const text = el('textarea', {maxlength:255, 'aria-label':'예약할 내용', placeholder:'예약할 내용 · 255자까지'});
        const at = field('예약 시각', {type:'datetime-local'});
        const messages = select('공지할 메시지', detail.messages.map(m => [m.id, m.text]), room.noticeId);
        return panel(row(title(room.name || '채팅방'), link('모든 채팅방', chatLink())),
            group('예약 메시지', caption('한국 시간 기준 · 1년 이내'), text,
                row(at, button('예약', () => save(path + '/schedule', {body:text.value, at:at.value}, '예약했어요.'), 'primary'))),
            group('채팅방 정렬 · 알림', row(...Object.entries(placements).map(([placement, name]) => {
                const choice = button(name, () => save(path + '/settings', {placement}));
                choice.setAttribute('aria-pressed', String(placement === room.placement));
                return choice;
            })), row(button(room.bypassQuiet ? '방해 금지 예외 해제' : '방해 금지 예외로 지정',
                () => save(path + '/settings', {bypassQuiet:!room.bypassQuiet})), link('방해 금지 시간', '#quiet'))),
            (detail.messages.length > 0 || room.notice) && group('메시지 공지',
                room.notice && el('p', {}, room.notice),
                detail.messages.length > 0 && row(messages, button('공지로 지정', () => save(path + '/notice', {id:messages.value}))),
                room.notice && button('공지 해제', () => save(path + '/notice', {id:''}))),
            group('놀이터 초대', button('옥상 놀이터에 초대', () => {
                if (confirm('이 채팅방에 옥상 놀이터 초대장을 보낼까요?')) return save(path + '/invite', {}, '초대장을 보냈어요.');
            })));
    }

    async function chat() {
        const id = new URLSearchParams(location.search).get('room');
        const [rooms, {pending}] = await Promise.all([organizer('/rooms'), organizer('')]);
        const current = rooms.find(r => r.roomId === id);
        const nodes = [roomTabs(id, 'chat')];
        if (id && !current) return [...nodes, panel(title('참여 중인 채팅방이 아니에요.'), link('모든 채팅방', chatLink()))];
        if (current) {
            nodes.push(preferences(current, await organizer('/rooms/' + encodeURIComponent(id))));
        } else {
            nodes.push(panel(title('채팅방 설정 · 예약'),
                !rooms.length && caption('참여 중인 채팅방이 없어요.'),
                ...rooms.map(r => el('div', {class:'studio-item'}, row(
                    el('a', {class:'studio-grow', href:'/chat/chatRoom?roomId=' + encodeURIComponent(r.roomId)}, r.name || '채팅방'),
                    caption(placements[r.placement] + (r.bypassQuiet ? ' · 방해 금지 예외' : '')), link('설정', chatLink(r.roomId)))))));
        }
        const scheduled = pending.filter(t => !id || t.roomId === id);
        if (scheduled.length) nodes.push(panel(title('예약 내역'), ...scheduled.map(t => el('article', {class:'studio-item'},
            el('strong', {}, rooms.find(r => r.roomId === t.roomId)?.name || '이전 채팅방'),
            el('p', {}, t.body), row(caption(t.failed ? '전송 실패' : stamp(t.at)),
                button(t.failed ? '삭제' : '예약 취소', () => save('/cancel/' + encodeURIComponent(t.id), {}, '목록에서 지웠어요.')))))));
        return nodes;
    }
    return {organizer, folders, trash, chat, reports, quiet};
};
