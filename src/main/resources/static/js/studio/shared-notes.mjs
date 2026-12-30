export function createNotes(env, {render, title, link, label, item, protect}) {
    const {StudyClient, StudyUI, Study} = env;
    const {api, el, row, panel, button, caption, field, select, dialog, notify, clock} = Study;
    const {stamp} = StudyUI;
    let folder = '';

    async function openNote(n) {
        const path = '/notes/' + n.id;
        let original = await api(path);
        const readonly = n.role === 'READ';
        const name = field('제목', {value: original.title, readonly, maxlength: 120});
        const body = el('textarea', {class: 'note-body', readonly, maxlength: 20000, 'aria-label': '메모 본문'}, original.content);
        const editor = readonly ? el('div', {}, env.StudyBlocks.render(body.value)) : env.StudyBlocks.memoEditor(body);
        function setBody(content) {
            body.value = content;
            if (readonly) editor.replaceChildren(env.StudyBlocks.render(content));
            else env.StudyBlocks.resetHistory(body);
        }
        const dir = field('폴더 이름', {value: n.folder || '', maxlength: 50});
        const changes = el('div', {'aria-live': 'polite'});
        const dirty = () => !readonly && (body.value !== original.content || name.value !== original.title);
        const preview = (text, value) => panel(title(text), el('strong', {}, value.title), el('pre', {}, value.content));
        function replace(value) {
            if (dirty() && !env.confirm('작성 중인 내용을 선택한 버전으로 바꿀까요?')) return;
            name.value = value.title;
            setBody(value.content);
            (editor.querySelector('.memo-blocks textarea') || body).focus();
        }
        let pending, copy;
        async function saveCopy() {
            if (!copy || copy.title !== name.value || copy.content !== body.value)
                copy = {title: name.value, content: body.value, color: 'MINT', pinned: false, creationKey: env.crypto.randomUUID()};
            const token = await StudyClient.request('/api/memos/csrf', {cache: 'no-store'});
            if (!token.ok) throw Error('개인 메모를 열 수 없어요. 로그인 상태를 확인해 주세요.');
            const csrf = await token.json();
            const saved = await StudyClient.request('/api/memos', {
                method: 'POST', headers: {
                    'Content-Type': 'application/json', [csrf.headerName]: csrf.token
                }, jsonBody: copy
            });
            if (!saved.ok) throw Error('새 메모로 보관하지 못했어요. 잠시 후 다시 시도해 주세요.');
            notify('내 메모에 사본을 저장했어요. 공유된 원본은 그대로예요.');
            render();
        }
        function conflict(latest) {
            if (latest.conflicted) {
                changes.replaceChildren(title('서버 저장본과 충돌했어요.'),
                    caption(n.role === 'OWNER' ? '내 메모에서 저장본을 다시 불러온 뒤 편집해 주세요.' :
                        '소유자가 저장본을 다시 불러와야 공유 메모를 편집할 수 있어요.'),
                    button('새 메모로 보관', saveCopy), button('반영 상태 확인', checkStatus));
                return;
            }
            changes.replaceChildren(title('다른 편집 내용이 있어요. 두 버전을 확인해 주세요.'),
                row(preview('내 입력', {title: name.value, content: body.value}), preview('최신 저장본', latest)),
                row(button('내 입력 복사', async () => {await env.navigator.clipboard.writeText(name.value + '\n' + body.value); notify('복사했어요.');}),
                    button('새 메모로 보관', saveCopy),
                    button('최신본에서 다시 편집', () => {
                        replace(latest);
                        if (body.value === latest.content && name.value === latest.title) {original = latest; showStatus();}
                    }), button('내 입력을 유지하고 병합', () => {original = latest; notify('최신본을 참고해 편집한 다음 저장해 주세요.');})));
        }
        function showStatus() {
            changes.replaceChildren();
            if (original.conflicted) changes.append(caption('저장본에 충돌이 있어요.'), button('최신본 비교', checkStatus));
            else if (original.pending) changes.append(caption('저장 요청을 받았어요. 반영 대기 중입니다.'), button('반영 상태 확인', checkStatus));
        }
        async function checkStatus() {
            const base = original;
            const latest = await api(path);
            if (base !== original || !d.open) return;
            if (!readonly && (latest.conflicted || latest.version !== base.version)) return conflict(latest);
            // The server trims titles and fills empty ones. Keep any edits made since the request.
            if (name.value === base.title) name.value = latest.title;
            if (body.value === base.content && body.value !== latest.content) setBody(latest.content);
            original = latest;
            showStatus();
            if (!latest.conflicted && !latest.pending) {
                changes.append(caption('저장한 내용이 반영됐어요.'));
                render();
            }
        }
        async function save() {
            if (original.pending && !dirty()) return checkStatus();
            if (!pending || pending.title !== name.value || pending.content !== body.value || pending.version !== original.version)
                pending = {title: name.value, content: body.value, version: original.version, operationKey: env.crypto.randomUUID()};
            const draft = pending;
            changes.replaceChildren(caption('저장 요청을 보내는 중입니다.'));
            try {
                const saved = await api(path, 'PUT', draft);
                if (saved.conflicted) return conflict(await api(path));
                original = {...draft, version: saved.version, pending: saved.pending};
                pending = null;
                showStatus();
                if (saved.pending) return;
                if (!dirty()) d.close();
                notify('저장했어요.'); render();
            } catch (error) {
                showStatus();
                if (error.status !== 409) throw error;
                conflict(await api(path));
            }
        }
        const d = dialog('메모', name, editor, !readonly && button('변경사항 저장', save, 'primary'), changes,
            row(dir, button('폴더 이동', async () => {
                await api(path + '/folder', 'PUT', {name: dir.value}); folder = dir.value.trim(); render(); notify('폴더를 변경했어요.');
            })));
        protect(d, dirty);
        showStatus();
        if (n.role !== 'OWNER') return;
        const email = field('회원 이메일', {type: 'email'});
        const role = select('권한', [['READ', '읽기'], ['EDIT', '편집']]);
        const list = el('div'), history = el('div');
        const grants = rows => list.replaceChildren(...rows.map(g => row(label(g.email), g.role === 'EDIT' ? '편집' : '읽기',
            button('해제', () => share(g.email, 'REMOVE')))));
        const share = async (email, role) => {
            await api(path + '/share', 'POST', {email, role});
            const updated = (await api('/notes')).find(x => x.id === n.id);
            if (updated) grants(updated.grants);
            notify('공유 설정을 변경했어요. 작성 중인 내용은 저장할 때 반영돼요.');
        };
        grants(n.grants);
        d.append(title('회원과 공유'), caption('같은 이메일을 입력하면 권한을 변경할 수 있어요.'),
            row(email, role, button('적용', () => share(email.value, role.value))), list,
            button('작업실 변경 이력', async () => {
                const edits = await api(path + '/edits');
                history.replaceChildren(caption('최근 ' + edits.length + '개 · 이전 버전을 불러온 후 저장하면 복원돼요.'),
                    ...edits.map(h => el('details', {}, el('summary', {}, h.editor + ' · ' + stamp(h.savedAt)),
                        preview('수정 전', h), preview('수정 후', {title: h.afterTitle, content: h.afterContent}),
                        button('이전 버전 불러오기', () => replace(h)))));
            }), history);
    }

    async function notes() {
        const [list, clips] = await Promise.all([api('/notes'), api('/video-notes').catch(() => [])]);
        const marks = new Map(clips.map(v => [v.memo, v]));
        const video = id => {
            const clip = marks.get(id);
            if (!clip) return null;
            return clip.available ? link(clock(clip.at) + '부터 보기', '/recommendation?id=' + clip.video + '&t=' + clip.at) :
                caption('추천에서 내려간 영상입니다.');
        };
        const dirs = [...new Set(list.map(n => n.folder).filter(Boolean))];
        if (folder && !dirs.includes(folder)) folder = '';
        const picker = select('폴더', [['', '전체'], ...dirs.map(v => [v, v])], folder);
        picker.onchange = () => {folder = picker.value; render();};
        return [panel(row(title('내 메모와 공유받은 메모'), picker, link('메모 쓰기', '/memos'), link('휴지통', '#trash')), caption('메모를 열어 폴더 이름을 입력하면 새 폴더로 이동해요.'),
            ...list.filter(n => !folder || n.folder === folder).map(n => item(label(n.title), video(n.id), caption(n.folder || '미분류'),
                caption(n.role === 'OWNER' ? (n.grants?.length ? '공유 중' : '내 메모') : n.owner + (n.role === 'EDIT' ? ' · 편집' : ' · 읽기')), button('열기', () => openNote(n)))),
            !list.length && caption('메모가 없어요.'))];
    }

    return notes;
}
