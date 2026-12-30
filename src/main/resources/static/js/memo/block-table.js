(() => {
    'use strict';

    const initial = '|  |  |\n| --- | --- |\n|  |  |';
    const maxCells = 1000;
    const isSeparator = row => row?.every(cell => /^:?-{3,}:?$/.test(cell.trim()));
    function decode(cell) {
        // Remove only the padding added by encode, not spaces typed in the cell.
        const value = cell.startsWith(' ') && cell.endsWith(' ') ? cell.slice(1, -1) : cell.trim();
        return value.replaceAll('&#124;', '|').replaceAll('&amp;', '&');
    }
    const encode = value => ' ' + value.replaceAll('&', '&amp;').replaceAll('|', '&#124;') + ' ';

    function read(raw) {
        // Keep original cell padding and column alignment, including uneven legacy rows.
        const rows = raw.split('\n').map(line => line.slice(1, -1).split('|'));
        const width = Math.max(...rows.map(row => row.length));
        const separator = isSeparator(rows[1]) ? rows.splice(1, 1)[0] : null;
        return {rows, separator, width};
    }

    function canEdit(raw) {
        const {rows, width} = read(raw);
        return rows.length * width <= maxCells;
    }

    function build(raw, commit) {
        const {el, notify} = window.Study;
        let {rows, separator, width} = read(raw);
        let currentRow = 0, currentColumn = 0, fields, active;
        const table = el('table', {'aria-label': '메모 표'});
        const rowDelete = el('button', {type: 'button', onclick: () => resize('row', -1)});
        const columnDelete = el('button', {type: 'button', onclick: () => resize('column', -1)});
        const actions = el('div', {class: 'memo-table-actions'},
            el('button', {type: 'button', title: '선택한 행 아래에 추가', onclick: () => resize('row', 1)}, '＋ 행'),
            el('button', {type: 'button', title: '선택한 열 오른쪽에 추가', onclick: () => resize('column', 1)}, '＋ 열'),
            rowDelete, columnDelete);

        function select(r, c) {
            if (active) active.className = '';
            currentRow = r;
            currentColumn = c;
            active = fields[r][c];
            active.className = 'is-current';
            rowDelete.textContent = (r + 1) + '행 삭제';
            rowDelete.disabled = r === 0;
            columnDelete.textContent = (c + 1) + '열 삭제';
            columnDelete.disabled = width === 1;
        }

        function save(next, divider, structural) {
            const lines = next.map(row => '|' + row.join('|') + '|');
            if (divider) lines.splice(1, 0, '|' + divider.join('|') + '|');
            if (!commit(lines.join('\n'), structural)) return false;
            rows = next;
            separator = divider;
            return true;
        }

        function resize(axis, delta) {
            const height = rows.length + (axis === 'row' ? delta : 0);
            const columns = width + (axis === 'column' ? delta : 0);
            if (height * columns > maxCells) return notify('표는 1,000칸까지 편집할 수 있어요.');
            const next = rows.map(row => [...row, ...Array(width - row.length).fill('  ')]);
            const divider = separator ? [...separator, ...Array(width - separator.length).fill(' --- ')]
                : Array(width).fill(' --- ');
            let r = currentRow, c = currentColumn;
            if (axis === 'row') {
                if (delta > 0) next.splice(++r, 0, Array(width).fill('  '));
                else next.splice(r, 1);
            } else {
                if (delta > 0) c++;
                for (const row of [...next, divider]) {
                    if (delta > 0) row.splice(c, 0, row === divider ? ' --- ' : '  ');
                    else row.splice(c, 1);
                }
            }
            if (!save(next, divider, true)) return;
            width = columns;
            render(Math.min(r, height - 1), Math.min(c, columns - 1));
            active.focus();
        }

        function field(r, c) {
            const input = el('input', {type: 'text', size: 8, value: decode(rows[r][c] ?? ''),
                'aria-label': (r + 1) + '행 ' + (c + 1) + '열', placeholder: r === 0 ? '열 제목' : ''});
            input.addEventListener('focus', () => select(r, c));
            input.addEventListener('input', () => {
                const next = rows.slice();
                next[r] = rows[r].slice();
                while (next[r].length < c) next[r].push('  ');
                next[r][c] = encode(input.value);
                // A literal row of dashes must not become a Markdown divider after reopening.
                const divider = separator || (isSeparator(next[1]) ? Array(width).fill(' --- ') : null);
                if (!save(next, divider, false)) input.value = decode(rows[r][c] ?? '');
            });
            input.addEventListener('keydown', event => {
                if (event.isComposing || event.keyCode === 229) return;
                if (!['Enter', 'ArrowUp', 'ArrowDown'].includes(event.key)) return;
                event.preventDefault();
                const up = event.key === 'ArrowUp' || (event.key === 'Enter' && event.shiftKey);
                const target = fields[r + (up ? -1 : 1)];
                if (target) target[c].focus();
                else if (!up && event.key === 'Enter') resize('row', 1);
            });
            return input;
        }

        function render(r, c) {
            fields = rows.map((row, index) => Array.from({length: width}, (_, col) => field(index, col)));
            const header = fields[0].map(input => el('th', {scope: 'col'}, input));
            const body = fields.slice(1).map(row => el('tr', {}, row.map(input => el('td', {}, input))));
            table.replaceChildren(el('thead', {}, el('tr', {}, header)), el('tbody', {}, body));
            select(r, c);
        }

        render(0, 0);
        return el('div', {class: 'memo-block-table'}, el('div', {class: 'memo-table-scroll'}, table), actions);
    }

    window.MemoBlockTable = {initial, canEdit, build};
})();
