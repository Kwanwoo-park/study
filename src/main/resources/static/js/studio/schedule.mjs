export function createSchedule(env, {render, title, link}, {current, params, openReview}) {
    const {api, el, panel, row, caption, button} = env.Study;
    const {agenda, addTask, monthView, dayLabel, monday, shift} = env.StudyCalendar;
    const requestedDay = params.get('date');
    let selectedDay = /^\d{4}-\d{2}-\d{2}$/.test(requestedDay) && !Number.isNaN(Date.parse(requestedDay)) &&
        new Date(requestedDay).toISOString().slice(0, 10) === requestedDay ? requestedDay : current;
    let selectedMonth = selectedDay.slice(0, 7);

    async function today() {
        const [month, focus] = await Promise.all([api('/month/' + current.slice(0, 7)), api('/focus')]);
        const plans = month.entries.filter(entry => entry.day === current);
        const heading = el('div', {class: 'cal-heading'}, title('오늘 · ' + dayLabel(current)), addTask(current));
        return [
            panel(heading, agenda(plans)),
            row(link('메모 쓰기', '/memos'), link('모임 열기', '#rooms'),
                link(focus.remaining ? '타이머 보기' : '집중 시작', '/todo#focus'),
                caption('오늘 집중 ' + focus.today + '분'))
        ];
    }

    async function week() {
        const start = monday(selectedDay);
        const end = shift(start, 6);
        const months = [...new Set([start.slice(0, 7), end.slice(0, 7)])];
        const list = (await Promise.all(months.map(m => api('/month/' + m)))).flatMap(m => m.entries);
        const weeksAgo = (Date.parse(monday(current)) - Date.parse(start)) / 604800000;
        function move(date) {
            selectedDay = date;
            selectedMonth = date.slice(0, 7);
            render();
        }
        const controls = el('div', {class: 'cal-heading'}, title(start.slice(0, 4) + '년 ' + dayLabel(start) + ' – ' + dayLabel(end)),
            el('button', {type: 'button', class: 'cal-step', 'aria-label': '지난주', onclick: () => move(shift(selectedDay, -7))}, '‹'),
            el('button', {type: 'button', class: 'cal-step', 'aria-label': '다음 주', onclick: () => move(shift(selectedDay, 7))}, '›'),
            button('이번 주', () => move(current)));
        const periods = list.filter(e => e.startDate && e.day >= start && e.day <= end &&
            (e.day === start || e.day === e.startDate));
        const days = Array.from({length: 7}, (_, i) => {
            const date = shift(start, i);
            const entries = list.filter(e => !e.startDate && e.day === date);
            const heading = el('h3', {}, el('time', {datetime: date, 'aria-current': date === current && 'date'}, dayLabel(date)));
            const body = entries.length ? agenda(entries) : null;
            return el('section', {class: 'cal-day'}, heading, body, addTask(date, true));
        });
        return [el('div', {class: 'cal-week'}, controls,
            periods.length > 0 && el('section', {class: 'cal-day'}, el('h3', {}, '기간 일정'), agenda(periods)), ...days),
        weeksAgo >= 0 && weeksAgo <= 52 && link('주간 회고', '/todo/week?weeksAgo=' + weeksAgo)].filter(Boolean);
    }

    async function month() {
        const m = await api('/month/' + selectedMonth);
        const view = monthView({
            month: m.month, today: current, entries: m.entries, selected: selectedDay,
            onSelect(date) {selectedDay = date;},
            onMonth(value, date) {selectedMonth = value; selectedDay = date || current; render();}
        });
        const review = el('details', {class: 'cal-review'}, el('summary', {}, Number(m.month.slice(5)) + '월 회고'),
            row('할 일 완료 ' + m.completed + '건', '글 ' + m.posts + '개', '일기 ' + m.diaries + '편', '집중 ' + m.minutes + '분'));
        if (openReview) {
            review.open = true;
            return [review, view];
        }
        return [view, review];
    }

    return {today, week, month};
}
