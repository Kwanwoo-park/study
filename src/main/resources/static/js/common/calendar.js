(() => {
    // CalendarService dates are Korean calendar days, independent of the browser time zone.
    const dateFormat = new Intl.DateTimeFormat('ko-KR', {month:'long', day:'numeric', weekday:'short', timeZone:'UTC'});
    const dayLabel = day => dateFormat.format(new Date(day));
    const shift = (day, days) => new Date(Date.parse(day) + days * 86400000).toISOString().slice(0, 10);
    const monday = day => shift(day, -((new Date(day).getUTCDay() + 6) % 7));
    const records = new Set(['게시글', '일기', '완료', '그룹 완료']);
    const appointments = new Set(['약속', '모임']);
    const kind = entry => records.has(entry.kind) ? 'record' : appointments.has(entry.kind) ? 'meeting' : 'task';

    function node(tag, cls, ...children) {
        const el = document.createElement(tag);
        if (cls) el.className = cls;
        el.append(...children);
        return el;
    }
    function action(text, label, run) {
        const button = node('button', '', text);
        button.type = 'button';
        button.setAttribute('aria-label', label);
        button.onclick = run;
        return button;
    }
    function addTask(day, compact = false) {
        const link = node('a', 'cal-add', compact ? '＋' : '+ 할 일');
        link.title = '할 일 추가';
        link.href = '/todo?date=' + day;
        link.setAttribute('aria-label', dayLabel(day) + ' 할 일 추가');
        return link;
    }
    function entryRow(entry) {
        const text = node('span', 'cal-text', entry.title || '제목 없음');
        if (entry.startDate) text.append(node('small', 'cal-period', entry.startDate + ' ~ ' + entry.endDate));
        const item = node(entry.link ? 'a' : 'div', 'cal-entry cal-' + kind(entry),
            node('span', 'cal-kind', entry.kind), text);
        if (entry.link) item.href = entry.link;
        return item;
    }
    function agenda(entries, {expanded = false} = {}) {
        const list = node('div', 'cal-list');
        const plans = entries.filter(e => !records.has(e.kind));
        const history = entries.filter(e => records.has(e.kind));
        // Meetings already carry a time in the server-supplied title.
        list.append(...plans.filter(e => appointments.has(e.kind)).map(entryRow),
            ...plans.filter(e => !appointments.has(e.kind)).map(entryRow));
        if (!entries.length) list.append(node('p', 'cal-empty', '예정된 일정이 없어요.'));
        if (history.length) {
            const past = node('details', 'cal-history', node('summary', '', '완료한 일과 기록 ' + history.length + '건'),
                ...history.map(entryRow));
            past.open = expanded;
            list.append(past);
        }
        return list;
    }

    function monthView({month, today, entries, selected, onSelect, onMonth}) {
        const byDay = new Map();
        for (const entry of entries) {
            if (!byDay.has(entry.day)) byDay.set(entry.day, []);
            byDay.get(entry.day).push(entry);
        }
        const first = month + '-01';
        const initial = selected?.startsWith(month) ? selected :
            today.startsWith(month) ? today : entries.find(e => !records.has(e.kind))?.day || entries[0]?.day || first;
        const grid = node('div', 'cal-grid');
        const details = node('section', 'cal-agenda');
        details.setAttribute('aria-live', 'polite');
        const cells = new Map();
        let lastDay = initial;
        const all = action('전체', '한 달 전체 보기', () => select(null));
        function select(day) {
            const periods = (byDay.get(day) || []).filter(e => e.startDate);
            cells.forEach((cell, key) => {
                cell.setAttribute('aria-pressed', String(key === day));
                cell.dataset.inPeriod = String(periods.some(e => e.startDate <= key && key <= e.endDate));
            });
            const switching = details.contains(document.activeElement);
            const heading = node('h2', '', day ? dayLabel(day) : '한 달 전체');
            const bar = node('div', 'cal-heading', heading);
            if (day) {
                lastDay = day;
                bar.append(addTask(day), all);
            } else bar.append(action('돌아가기', '선택한 날짜로 돌아가기', () => select(lastDay)));
            details.replaceChildren(bar);
            if (switching) bar.lastElementChild.focus({preventScroll:true});
            if (day) {
                onSelect(day);
                details.append(agenda(byDay.get(day) || []));
            } else if (byDay.size) {
                for (const [date, list] of byDay) {
                    // Show each period only on its first visible day in the overview.
                    const visible = list.filter(e => !e.startDate || date === first || date === e.startDate);
                    if (!visible.length) continue;
                    const jump = action(dayLabel(date), dayLabel(date) + ' 일정 보기', () => {
                        select(date);
                        cells.get(date).focus();
                    });
                    jump.className = 'cal-jump';
                    details.append(jump, agenda(visible, {expanded:true}));
                }
            } else details.append(agenda([]));
        }

        const [year, number] = month.split('-').map(Number);
        const pick = node('input', 'cal-month');
        pick.type = 'month';
        pick.value = month;
        pick.min = '0001-01';
        pick.max = '9999-12';
        pick.setAttribute('aria-label', '조회 월');
        pick.onchange = () => {
            if (/^\d{4}-(0[1-9]|1[0-2])$/.test(pick.value) && pick.value >= pick.min && pick.value <= pick.max) onMonth(pick.value);
            else pick.value = month;
        };
        const move = n => {
            const date = new Date(first);
            date.setUTCMonth(number - 1 + n);
            onMonth(date.toISOString().slice(0, 7));
        };
        const prev = action('‹', '이전 달', () => move(-1));
        const next = action('›', '다음 달', () => move(1));
        prev.disabled = month === pick.min;
        next.disabled = month === pick.max;
        const reset = action('오늘', '오늘 일정 보기', () => {
            if (today.startsWith(month)) select(today);
            else onMonth(today.slice(0, 7), today);
        });
        const controls = node('div', 'cal-heading', pick, prev, next, reset);
        prev.className = next.className = 'cal-step';
        grid.setAttribute('aria-label', year + '년 ' + number + '월 날짜별 일정');
        for (const name of '일월화수목금토') grid.append(node('span', 'cal-weekday', name));
        for (let i = 0; i < new Date(first).getUTCDay(); i++) grid.append(node('span'));
        const last = new Date(first);
        last.setUTCMonth(number, 0);
        for (let i = 1; i <= last.getUTCDate(); i++) {
            const day = month + '-' + String(i).padStart(2, '0');
            const list = byDay.get(day) || [];
            const cell = action(node('span', 'cal-number', String(i)), day + ', 일정 ' + list.length + '건', () => select(day));
            cell.dataset.day = day;
            if (day === today) cell.setAttribute('aria-current', 'date');
            const dots = node('span', 'cal-dots');
            for (const type of new Set(list.map(kind))) dots.append(node('span', 'cal-' + type));
            if (list.length) cell.title = '일정 ' + list.length + '건';
            cell.append(dots);
            grid.append(cell);
            cells.set(day, cell);
        }
        grid.onkeydown = event => {
            const step = {ArrowUp:-7, ArrowDown:7, ArrowLeft:-1, ArrowRight:1}[event.key];
            if (!step || !event.target.dataset.day) return;
            event.preventDefault();
            const day = shift(event.target.dataset.day, step);
            if (cells.has(day)) { select(day); cells.get(day).focus(); }
        };
        select(initial);
        return node('div', 'calendar-view', node('section', 'cal-month-pane', controls, grid), details);
    }

    const more = document.querySelector('.planner-more');
    if (more) {
        document.addEventListener('click', event => {
            if (!more.contains(event.target) || event.target.closest('a,button')) more.open = false;
        });
        more.addEventListener('keydown', event => {
            if (event.key === 'Escape') { more.open = false; more.querySelector('summary').focus(); }
        });
        more.addEventListener('focusout', event => {
            if (event.relatedTarget && !more.contains(event.relatedTarget)) more.open = false;
        });
    }
    window.StudyCalendar = {monthView, agenda, addTask, dayLabel, monday, shift};
})();
