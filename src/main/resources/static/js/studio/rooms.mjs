export function createRooms(env, view, {root, params, current, roomTabs, roomLink, organizer}) {
    const {render, title, link, label, empty, item, protect} = view;
    const {location, Study, StudyUI, StudyCalendar} = env;
    const {api, el, row, panel, button, caption, field, select, dialog, notify} = Study;
    const {stamp} = StudyUI;
    const {dayLabel} = StudyCalendar;
    let room = params.get('room');

    async function confirmPolls(path) {
        const detail = await organizer(path);
        const list = [];
        for (const p of detail.polls.filter(p => p.closed && detail.canConfirm.includes(p.id))) {
            const max = Math.max(...p.counts);
            if (!max) continue;
            const date = field('약속 시각 · 한국 시간', {type: 'datetime-local'});
            list.push(item(label(p.title), date, ...p.options.map((name, index) => p.counts[index] === max &&
                button(name + ' · ' + max + '표 확정', async () => {
                    if (!date.value) throw Error('약속 시각을 선택해 주세요.');
                    if (env.confirm(name + ' · ' + date.value.replace('T', ' ') + '에 확정할까요?')) {
                        await organizer(path + '/meeting', {pollId: p.id, option: index, at: date.value});
                        await render();
                    }
                }))));
        }
        return list.length ? el('details', {class: 'studio-panel'}, el('summary', {}, '약속을 확정할 투표 ' + list.length + '건'), ...list) : null;
    }

    const states = {OPEN: '대기', DOING: '진행 중', DONE: '완료'};
    function revisionControls(inputs, submit, load, describe, apply, stale = false) {
        const controls = el('div', {'aria-live': 'polite'});
        const save = button('저장', async () => {
            const active = inputs.filter(input => !input.disabled);
            active.forEach(input => input.disabled = true);
            try {
                await submit();
            } catch (error) {
                if (error.status !== 409) throw error;
                await compare();
            } finally {
                active.forEach(input => input.disabled = false);
            }
        }, 'primary');
        async function compare() {
            controls.replaceChildren(caption('저장본이 바뀌었어요. 최신본을 확인하고 있어요.'));
            try {
                const latest = await load();
                if (!latest) {
                    controls.replaceChildren(caption('더 이상 편집할 수 없어요. 입력한 내용을 복사해 주세요.'));
                    return;
                }
                function resolve(keep) {
                    if (!keep && !env.confirm('입력한 내용을 최신본으로 바꿀까요?')) return;
                    apply(latest, keep);
                    controls.replaceChildren(save, caption('내용을 확인한 뒤 저장해 주세요.'));
                }
                controls.replaceChildren(panel(title('다른 참여자가 수정한 최신본'), el('pre', {}, describe(latest)),
                    caption('위 입력칸은 그대로예요. 병합하면 직접 바꾼 항목만 유지됩니다.'),
                    row(button('내 입력을 유지하고 병합', () => resolve(true)), button('최신본 불러오기', () => resolve(false)))));
            } catch (error) {
                controls.replaceChildren(caption('입력은 유지하고 있어요.'), button('최신본 다시 조회', compare));
                throw error;
            }
        }
        if (stale) compare().catch(notify);
        else controls.append(save);
        return controls;
    }

    function taskEditor(path, data, task, meetingId, selection = '', onSaved) {
        const key = env.crypto.randomUUID();
        const body = field('그룹 할 일', {value: task?.body || selection, maxlength: 255, class: 'studio-grow'});
        const due = field('마감일', {type: 'date', value: task?.due});
        const person = select('담당자', data.members.map(m => [m.id, m.name]), task?.assigneeId);
        if (task && !task.removable) person.disabled = true;
        const state = select('진행 상태', Object.entries(states), task?.state);
        const dirty = () => body.value !== task.body || due.value !== (task.due || '') ||
            Number(person.value) !== task.assigneeId || state.value !== task.state;
        async function submit() {
            const values = {body: body.value, due: due.value || null, assignee: Number(person.value)};
            if (task) await api('/tasks/' + task.id, 'PATCH', {...values, state: state.value, revision: task.revision});
            else await api(path + '/tasks', 'POST', {...values, key, meetingId});
            d.close(); onSaved?.(); render();
        }
        async function load() {
            const room = await api(path);
            const latest = room.tasks.find(t => t.id === task.id);
            return latest?.editable && {...latest, members: room.members};
        }
        function apply(latest, keep) {
            if (!keep || body.value === task.body) body.value = latest.body;
            if (!keep || due.value === (task.due || '')) due.value = latest.due || '';
            if (!keep || state.value === task.state) state.value = latest.state;
            const selected = Number(person.value);
            const keepPerson = keep && latest.removable && selected !== task.assigneeId && latest.members.some(m => m.id === selected);
            person.replaceChildren(...latest.members.map(m => el('option', {value: m.id}, m.name)));
            person.value = keepPerson ? selected : latest.assigneeId;
            person.disabled = !latest.removable;
            task = latest;
        }
        const describe = t => [t.assignee, t.due || '마감 없음', states[t.state]].join(' · ') + '\n' + t.body;
        const d = dialog(task ? '할 일 편집' : meetingId ? '회의록에서 배정' : '새 그룹 할 일', body, row(person, due, task && state),
            task ? revisionControls([body, due, person, state], submit, load, describe, apply) : button('배정', submit, 'primary'));
        if (task) protect(d, dirty);
    }

    function target(node, match) {
        if (match) {node.classList.add('studio-target'); node.tabIndex = -1;}
        return node;
    }

    let activeMeeting = params.get('meeting');
    async function meetingPanel(path, code, data) {
        const rows = el('div');
        const names = {YES: '참석', NO: '불참', MAYBE: '미정'};
        const selected = activeMeeting;
        let page = 0;
        const seen = new Set();
        function meeting(m) {
            seen.add(m.id);
            const url = path + '/meetings/' + m.id;
            const responses = m.replies.map(r => r.name + ' · ' + names[r.answer]).join(' / ');
            const my = m.replies.find(r => r.mine)?.answer;
            const related = data.tasks.filter(t => t.meetingId === m.id);
            const owner = root.dataset.owner;
            const key = owner && 'study:meeting:' + owner + ':' + code + ':' + m.id;
            const editLabel = m.manager ? '회의록 · 일정 변경' : '공동 회의록';
            function readDraft() {
                if (!key) return null;
                try {
                    const draft = JSON.parse(env.localStorage.getItem(key));
                    if (Number.isSafeInteger(draft?.revision) &&
                        (draft.notes == null || typeof draft.notes === 'string' && draft.notes.length <= 8000) &&
                        (draft.at == null || typeof draft.at === 'string')) return draft;
                } catch {}
                return null;
            }
            const edit = () => {
                let base = m;
                const notes = el('textarea', {class: 'note-body', maxlength: 8000, 'aria-label': '공동 회의록'}, m.notes || '');
                const at = field('약속 시각 · 한국 시간', {type: 'datetime-local', value: m.at.slice(0, 16)});
                const changedTime = () => base.manager && at.value !== base.at.slice(0, 16);
                const dirty = () => notes.value !== (base.notes || '') || changedTime();
                const draft = readDraft();
                if (draft) {
                    base = {...m, revision: draft.revision};
                    if (draft.notes != null) notes.value = draft.notes;
                    if (base.manager && draft.at != null) at.value = draft.at;
                }
                let backedUp = false;
                const status = caption('');
                const discard = button('임시본 삭제', () => {
                    if (!env.confirm('이 브라우저의 임시본을 삭제하고 편집을 닫을까요?')) return;
                    if (backup(false)) d.close();
                });
                function backup(keep = dirty()) {
                    if (!key) return false;
                    backedUp = false;
                    try {
                        if (keep) env.localStorage.setItem(key, JSON.stringify({
                            revision: base.revision, notes: notes.value === (base.notes || '') ? null : notes.value,
                            at: changedTime() ? at.value : null
                        }));
                        else env.localStorage.removeItem(key);
                        backedUp = keep;
                        editButton.textContent = keep ? '임시 회의록 복구' : editLabel;
                        discard.hidden = !keep;
                        status.textContent = keep ? '이 브라우저에 임시저장했어요. 저장해야 다른 참여자에게 보여요.' : '';
                        return true;
                    } catch {
                        status.textContent = '이 브라우저에서 임시본을 관리할 수 없어요. 닫기 전에 내용을 복사해 주세요.';
                        return false;
                    }
                }
                discard.hidden = !draft;
                if (draft) backup();
                for (const input of [notes, at]) input.addEventListener('input', () => backup());
                async function submit() {
                    if (base.manager && !at.value) throw Error('약속 시각을 확인해 주세요.');
                    await api(url, 'PUT', {revision: base.revision, notes: notes.value, at: changedTime() ? at.value : null});
                    backup(false);
                    d.close(); render();
                }
                function apply(latest, keep) {
                    if (!keep || notes.value === (base.notes || '')) notes.value = latest.notes || '';
                    if (!keep || !latest.manager || !changedTime()) at.value = latest.at.slice(0, 16);
                    at.disabled = !latest.manager;
                    base = latest;
                    backup();
                }
                const describe = t => stamp(t.at) + ' · 한국 시간\n' + (t.notes || '내용 없음');
                const linked = el('div');
                const draw = () => linked.replaceChildren(...related.map(t => item(label(t.body), caption(t.assignee + ' · ' + states[t.state]),
                    t.editable && button('수정', () => taskEditor(path, data, t, null, '', refresh)))));
                async function refresh() {
                    const updated = await api(path);
                    related.splice(0, related.length, ...updated.tasks.filter(t => t.meetingId === m.id)); draw();
                }
                const d = dialog('공동 회의록', caption(m.title), m.manager && row('약속 시각 (한국)', at), notes,
                    row(status, discard),
                    row(revisionControls([notes, at], submit, () => api(url), describe, apply, draft && draft.revision !== m.revision), button('선택한 문장 배정', () => {
                        const value = notes.value.slice(notes.selectionStart, notes.selectionEnd).trim();
                        if (!value || value.length > 255) throw Error('회의록에서 255자 이내로 문장을 선택해 주세요.');
                        taskEditor(path, data, null, m.id, value, () => refresh().catch(notify));
                    })), caption('배정은 즉시 반영돼요. 수정한 회의록은 따로 저장해 주세요.'), linked);
                draw();
                protect(d, dirty, () => backedUp);
            };
            function repeat() {
                const weeks = field('반복 주 수', {type: 'number', value: 4, min: 1, max: 12});
                const d = dialog('매주 같은 시각에 반복', caption('다음 주부터 1~12회 추가합니다. 각 회차의 참석 여부와 회의록은 따로 관리됩니다.'),
                    row(weeks, button('회차 추가', async () => {
                        await api(url + '/repeat?weeks=' + Number(weeks.value), 'POST');
                        d.close(); render();
                    })));
            }
            const match = String(m.id) === selected;
            const summary = el('summary', {}, el('span', {}, el('strong', {}, m.title),
                caption((m.at.slice(0, 4) === current.slice(0, 4) ? '' : m.at.slice(0, 4) + '년 ') + dayLabel(m.at.slice(0, 10)) + ' · ' + m.at.slice(11, 16))), caption(names[my] || '응답 전'));
            const attendance = Object.entries(names).map(([value, name]) => {
                const choice = button(name, async () => {
                    await api(url + '/attendance?answer=' + value, 'PUT');
                    activeMeeting = String(m.id);
                    render();
                }, my === value ? 'primary' : '');
                choice.setAttribute('aria-pressed', String(my === value));
                return choice;
            });
            const editButton = button(readDraft() ? '임시 회의록 복구' : editLabel, edit);
            const card = el('details', {class: 'studio-item meeting-item', open: match}, summary,
                row(...attendance), caption(responses || '아직 응답이 없어요.'),
                row(editButton,
                    link('더치페이', '/account/payments?room=' + encodeURIComponent(code) + '&meeting=' + m.id),
                    m.manager && m.repeatable && button('매주 반복', repeat),
                    link('통화하러 가기', '/chat/chatRoom?roomId=' + encodeURIComponent(code))),
                related.length > 0 && caption('남은 할 일 ' + related.filter(t => !t.done).length + '건'));
            card.addEventListener('toggle', () => {
                if (!card.isConnected) return;
                if (card.open) activeMeeting = String(m.id);
                else if (String(m.id) === activeMeeting) activeMeeting = null;
            });
            return target(card, match);
        }
        const more = button('더 보기', load);
        async function load() {
            const batch = await api(path + '/meetings?page=' + page);
            if (!page && selected && !batch.some(m => String(m.id) === selected)) {
                try {rows.append(meeting(await api(path + '/meetings/' + encodeURIComponent(selected))));}
                catch (e) {rows.append(target(item(caption(e.status === 404 ? '해당 약속을 찾을 수 없어요.' : e.message)), true));}
            }
            if (!page && !batch.length && !selected) rows.append(caption('채팅 투표를 약속으로 확정하면 여기에 표시됩니다.'));
            rows.append(...batch.filter(m => !seen.has(m.id)).map(meeting));
            more.hidden = batch.length < 10;
            page++;
        }
        await load();
        return panel(row(title('모임 · 회의록'), caption('한국 시간 기준')), rows, more);
    }

    async function rooms() {
        const list = await api('/rooms');
        if (!list.length) return [roomTabs(null, 'meetings'), empty('참여 중인 채팅방이 없어요.')];
        const missing = room !== null && !list.some(r => r.id === room);
        if (room === null) room = list[0].id;
        const options = list.map(r => [r.id, r.name]);
        if (missing) options.unshift(['', '방을 선택해 주세요']);
        const pick = select('채팅방', options, room);
        const section = params.has('meeting') ? 'meetings' :
            params.has('task') || params.get('section') === 'tasks' ? 'tasks' :
                params.get('section') === 'manage' ? 'manage' : 'meetings';
        pick.onchange = () => {if (pick.value) location.assign(roomLink(pick.value, 'section', section));};
        if (missing) return [panel(title('이 채팅방에 참여하고 있지 않아요.'), pick)];
        const path = '/rooms/' + encodeURIComponent(room);
        const data = await api(path);
        const change = async (...args) => {await api(...args); render();};
        const header = el('div', {class: 'room-heading'}, pick, roomTabs(room, section));
        if (section === 'meetings') {
            const [meetings, polls] = await Promise.all([
                meetingPanel(path, room, data).catch(e => panel(caption(e.message), button('다시 시도', render))),
                confirmPolls(path).catch(() => caption('투표를 불러오지 못했어요.'))
            ]);
            return [header, polls, meetings].filter(Boolean);
        }
        if (section === 'manage') return [header, ...roomSettings(path, data, change)];

        const selected = params.get('task');
        const tasks = data.tasks.map(t => {
            const late = !t.done && t.due && t.due < current;
            const due = caption(t.assignee + ' · ' + (late ? '기한 지남 · ' : '') + (t.due || '기한 없음'));
            if (late) due.classList.add('overdue');
            const match = String(t.id) === selected;
            const description = el('span', {}, el('strong', {}, t.body), due);
            const status = caption(states[t.state]);
            if (!t.meetingId && !t.editable && !t.removable) {
                return target(el('div', {class: 'studio-item task-info'}, description, status), match);
            }
            return target(el('details', {class: 'studio-item task-item', open: match},
                el('summary', {}, description, status),
                row(t.editable && button(t.done ? '다시 열기' : '완료', () => change('/tasks/' + t.id + '?done=' + !t.done, 'PUT')),
                    t.meetingId && link('회의록', roomLink(room, 'meeting', t.meetingId)),
                    t.editable && button('수정', () => taskEditor(path, data, t)),
                    t.removable && button('삭제', () => {if (env.confirm('할 일을 삭제할까요?')) return change('/tasks/' + t.id, 'DELETE');}, 'danger'))),
                match);
        });
        if (selected && !data.tasks.some(t => String(t.id) === selected)) tasks.unshift(target(item(caption('해당 할 일이 없어요.')), true));
        const listPanel = panel(row(title('그룹 할 일'), button('새 할 일', () => taskEditor(path, data), 'primary')),
            ...tasks, !tasks.length && caption('배정된 할 일이 없어요.'));
        return [header, target(listPanel, !selected && params.get('section') === 'tasks')];
    }

    function roomSettings(path, data, change) {
        const notice = field('공지 입력 · 비우면 해제', {value: data.announcement || '', maxlength: 500, class: 'studio-grow'});
        const name = id => data.members.find(m => m.id === id)?.name || '없음';
        const people = select('역할을 맡을 회원', data.members.map(m => [m.id, m.name]));
        const roles = data.hostId || data.canDelegate ? panel(title('방장 ' + name(data.hostId) + ' · 부방장 ' + name(data.deputyId)),
            data.canDelegate && row(people, button('방장 위임', () => {
                if (env.confirm('방장 권한을 넘길까요?')) return change(path + '/roles', 'PUT', {role: 'HOST', member: Number(people.value)});
            }), button('부방장 지정', () => change(path + '/roles', 'PUT', {role: 'DEPUTY', member: Number(people.value)})),
                data.deputyId && button('부방장 해제', () => change(path + '/roles', 'PUT', {role: 'DEPUTY', member: null})))) : null;
        return [panel(title('방장 공지'), data.host ? row(notice, button('저장', () => change(path + '/notice', 'PUT', {body: notice.value}))) :
            el('p', {}, data.announcement || '등록된 공지가 없어요.')),
        panel(title('고정한 메시지'), ...data.pins.map(p => item(label(p.text),
            button('해제', () => change('/pins/' + p.id + '?pinned=false', 'PUT')))),
            !data.pins.length && caption('메시지 메뉴에서 고정할 수 있어요.')), roles].filter(Boolean);
    }

    return rooms;
}
