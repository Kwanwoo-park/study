(() => {
    // Both calendar pages receive the same Korean calendar dates from CalendarService.
    function mount(grid, {month, today, entries, onSelect, buttonClass = ''}) {
        const byDay = new Map();
        for (const entry of entries) {
            if (!byDay.has(entry.day)) byDay.set(entry.day, []);
            byDay.get(entry.day).push(entry);
        }
        const first = new Date(month + '-01T00:00:00Z');
        const last = new Date(first);
        last.setUTCMonth(first.getUTCMonth() + 1, 0);
        const days = new Map();
        grid.replaceChildren();
        grid.setAttribute('aria-label', '날짜별 일정');
        function select(day) {
            days.forEach((cell, key) => {
                cell.setAttribute('aria-pressed', String(key === day));
                cell.classList.toggle('primary', key === day);
            });
            onSelect(day, day ? byDay.get(day) || [] : entries);
        }
        for (const name of '일월화수목금토') {
            const label = document.createElement('small');
            label.textContent = name;
            grid.append(label);
        }
        for (let i = 0; i < first.getUTCDay(); i++) grid.append(document.createElement('span'));
        for (let i = 1; i <= last.getUTCDate(); i++) {
            const day = month + '-' + String(i).padStart(2, '0');
            const count = byDay.get(day)?.length || 0;
            const cell = document.createElement('button');
            cell.type = 'button';
            cell.className = buttonClass;
            cell.dataset.day = day;
            cell.textContent = String(i);
            cell.setAttribute('aria-label', day + ', 일정 ' + count + '건');
            if (day === today) cell.setAttribute('aria-current', 'date');
            const label = document.createElement('small');
            label.textContent = count ? count + '건' : day === today ? '오늘' : '';
            cell.append(label);
            cell.onclick = () => select(day);
            grid.append(cell);
            days.set(day, cell);
        }
        return select;
    }
    window.StudyCalendar = {mount};
})();
