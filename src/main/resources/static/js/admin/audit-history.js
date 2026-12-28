(() => {
    const {api, el, panel, row, field, select, button, caption} = Study;
    const at = stamp => stamp.slice(0, 19).replace('T', ' ');

    function entry(item) {
        const tone = item.status >= 500 ? 'bad' : item.status >= 400 ? 'warn' : 'good';
        return el('li', {},
            el('time', {datetime:item.at}, at(item.at)),
            el('span', {}, item.actor == null ? '관리자 미기록' : '관리자 #' + item.actor),
            el('code', {}, item.label),
            el('span', {class:'ops-badge is-' + tone}, 'HTTP ' + item.status));
    }

    window.adminAuditHistory = () => {
        const days = select('조회 기간', [['1','최근 1일'], ['7','최근 7일'], ['30','최근 30일']], '7');
        const outcome = select('처리 결과', [['all','결과 전체'], ['success','성공 · 2xx/3xx'], ['failed','실패 · 4xx/5xx']], 'all');
        const actor = field('관리자 ID', {inputmode:'numeric', maxlength:19, autocomplete:'off'});
        const path = field('요청 경로 검색', {type:'search', maxlength:100, autocomplete:'off'});
        const result = el('div');
        const feedback = el('p', {class:'studio-caption', role:'status'});
        let revision = 0;

        async function load(filters, cursors) {
            const ticket = ++revision;
            const query = new URLSearchParams(filters);
            if (cursors.length) query.set('cursor', cursors.at(-1));
            feedback.textContent = '관리 이력을 불러오는 중…';
            result.replaceChildren();
            try {
                const page = await api('/admin/audits?' + query);
                if (ticket !== revision) return;
                feedback.textContent = page.items.length
                    ? (cursors.length + 1) + '페이지 · ' + page.items.length + '건 · 최신순 · 한국 시간'
                    : '조회 조건에 해당하는 관리 이력이 없습니다.';
                const pager = row(cursors.length > 0 && button('이전 페이지', () => load(filters, cursors.slice(0, -1))),
                    page.nextCursor && button('다음 페이지', () => load(filters, [...cursors, page.nextCursor])));
                result.replaceChildren(pager, el('ol', {class:'ops-audits'}, page.items.map(entry)));
            } catch (error) {
                if (ticket !== revision) return;
                feedback.textContent = error.message;
                result.replaceChildren(button('다시 시도', () => load(filters, cursors)));
            }
        }

        function search() {
            const id = actor.value.trim();
            const route = path.value.trim();
            if ((id && !/^[1-9]\d{0,18}$/.test(id)) || /[\s?#]/.test(route)) {
                revision++;
                result.replaceChildren();
                feedback.textContent = '관리자 ID는 양의 정수로, 경로는 공백과 쿼리 문자열 없이 입력하세요.';
                return;
            }
            const filters = {days:days.value, result:outcome.value};
            if (id) filters.actor = id;
            if (route) filters.path = route;
            return load(filters, []);
        }
        function reset() {
            days.value = '7';
            outcome.value = 'all';
            path.value = actor.value = '';
            return search();
        }
        const filters = el('form', {class:'ops-tools', role:'search', onsubmit:event => {
            event.preventDefault();
            return search();
        }}, days, outcome, actor, path, el('button', {type:'submit', class:'studio-btn primary'}, '조회'),
            button('초기화', reset));
        filters.oninput = () => {
            revision++;
            result.replaceChildren();
            feedback.textContent = '조회 버튼을 누르면 변경한 조건으로 검색합니다.';
        };
        reset();
        return [panel(el('h2', {}, '관리 이력'), caption('관리자 변경 요청을 30건씩 조회합니다. 요청 경로의 일부로 검색할 수 있습니다.'),
            filters, feedback, result)];
    };
})();
