(() => {
    const tabs = document.querySelectorAll('#task-tabs a');
    const personal = document.getElementById('personal-tasks');
    const tools = document.getElementById('task-tools');
    const {api, el, panel, row, caption, button, select, field, clock, notify} = Study;
    let version = 0;
    let timer;
    const link = (text, href) => el('a', {class:'studio-btn', href}, text);
    const taskLink = task => task.room
        ? '/studio?' + new URLSearchParams({room:task.room, task:task.id}) + '#rooms'
        : '/todo?task=' + task.id;

    async function group(revision) {
        const targets = await api('/focus/targets');
        const assigned = targets.filter(task => task.kind === 'TASK');
        const heading = row(el('h2', {}, '내게 배정된 일'), link('그룹별 관리', '/studio?section=tasks#rooms'));
        const items = assigned.map(task => {
            const start = button('25분 집중', async () => {
                await api('/focus/target?minutes=25&kind=TASK&id=' + task.id, 'POST');
                if (revision === version) location.hash = 'focus';
            });
            return el('div', {class:'studio-item'}, row(
                el('a', {class:'studio-grow', href:taskLink(task)}, task.title),
                caption('이번 주 ' + task.minutes + '분'), start));
        });
        return [panel(heading, items.length ? items : caption('배정된 그룹 할 일이 없습니다.'))];
    }

    async function focus(revision) {
        const [state, targets] = await Promise.all([api('/focus'), api('/focus/targets')]);
        if (revision !== version) return [];
        const choices = select('집중할 할 일', [['','자유 집중'], ...targets.map(t =>
            [t.kind + '-' + t.id, (t.room ? '그룹 · ' : '개인 · ') + t.title])]);
        const duration = field('집중 시간(분)', {type:'number', min:5, max:90, value:state.minutes || 25});
        const display = el('div', {class:'focus-display', role:'timer'});
        async function start() {
            if (!duration.reportValidity()) return;
            const [kind, id] = choices.value.split('-');
            const params = new URLSearchParams({minutes:duration.value});
            if (kind) { params.set('kind', kind); params.set('id', id); }
            await api((kind ? '/focus/target?' : '/focus?') + params, 'POST');
            if (revision === version) render();
        }
        if (state.remaining > 0) {
            const end = Date.now() + state.remaining;
            function tick() {
                display.textContent = clock(Math.ceil((end - Date.now()) / 1000));
                if (Date.now() >= end) {
                    notify('집중을 마쳤어요. 잠시 쉬어 가세요.');
                    render();
                }
            }
            display.textContent = clock(Math.ceil(state.remaining / 1000));
            timer = setInterval(tick, 500);
        } else {
            duration.oninput = () => display.textContent = clock(duration.value * 60);
            duration.oninput();
        }
        return [
            panel(el('h2', {}, '집중 타이머'), display, state.remaining > 0
                ? button('중단하기', async () => { await api('/focus','DELETE'); if (revision === version) render(); }, 'danger')
                : row(choices, duration, '분', button('시작', start, 'primary')),
                caption('시간을 채우면 자동으로 기록돼요. 중단한 시간은 제외해요.')),
            panel(row(el('h2', {}, '집중 기록'), link('주간 회고', '/todo/week')),
                caption('오늘 ' + state.today + '분 · 최근 7일 ' + state.week + '분'),
                ...targets.filter(t => t.minutes > 0).map(t => row(
                    el('a', {class:'studio-grow', href:taskLink(t)}, t.title), caption('이번 주 ' + t.minutes + '분'))))
        ];
    }

    async function render() {
        const revision = ++version;
        clearInterval(timer);
        const active = ['#focus', '#group'].includes(location.hash) ? location.hash : '#personal';
        tabs.forEach(tab => {
            if (tab.hash === active) tab.setAttribute('aria-current', 'page');
            else tab.removeAttribute('aria-current');
        });
        personal.hidden = active !== '#personal';
        tools.hidden = !personal.hidden;
        if (tools.hidden) {
            tools.replaceChildren();
            return;
        }
        document.getElementById('selectedTask')?.close();
        tools.replaceChildren(caption('불러오는 중…'));
        try {
            const content = active === '#group' ? await group(revision) : await focus(revision);
            if (revision === version) tools.replaceChildren(...content);
        } catch (error) {
            if (revision === version) tools.replaceChildren(panel(error.message, button('다시 시도', render)));
        }
    }

    window.addEventListener('hashchange', render);
    window.addEventListener('pagehide', () => { version++; clearInterval(timer); });
    window.addEventListener('pageshow', event => { if (event.persisted) render(); });
    render();
})();
