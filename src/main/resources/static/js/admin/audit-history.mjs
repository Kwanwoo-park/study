import {opsComponents, at} from './ops-components.mjs';

export function createAuditHistory({Study}) {
    const {api, el, panel, row, field, select, button, caption} = Study;
    const {title, badge} = opsComponents(Study);

    function entry(item) {
        const tone = item.status >= 500 ? 'bad' : item.status >= 400 ? 'warn' : 'good';
        return el('li', {},
            el('time', {datetime:item.at}, at(item.at)),
            el('span', {}, item.actor == null ? '관리자 미기록' : '관리자 #' + item.actor),
            el('code', {}, item.label),
            badge('HTTP ' + item.status, tone));
    }

    return function auditHistory() {
        const days = select('조회 기간', [['1','최근 1일'], ['7','최근 7일'], ['30','최근 30일']], '7');
        const outcome = select('처리 결과', [['all','결과 전체'], ['success','성공 · 2xx/3xx'], ['failed','실패 · 4xx/5xx']], 'all');
        const actor = field('관리자 ID', {inputmode:'numeric', maxlength:19, autocomplete:'off'});
        const path = field('요청 경로 검색', {type:'search', maxlength:100, autocomplete:'off'});
        const defaults = {days:'7', result:'all'};
        const outcomes = {all:'결과 전체', success:'성공', failed:'실패'};
        const feedback = el('div', {role:'status', id:'audit-feedback', tabindex:-1});
        const notice = el('div', {role:'status'});
        const summary = el('p', {class:'ops-audit-result studio-caption', tabindex:-1, role:'status'});
        const result = el('div');
        let applied = defaults;
        let revision = 0, pending = false, dirty = false;
        let pageButtons = [];

        function setFields(filters) {
            days.value = filters.days;
            outcome.value = filters.result;
            actor.value = filters.actor || '';
            path.value = filters.path || '';
        }

        function updateDraft() {
            const changed = !pending && (days.value !== applied.days || outcome.value !== applied.result
                || actor.value.trim() !== (applied.actor || '') || path.value.trim() !== (applied.path || ''));
            if (changed !== dirty) {
                dirty = changed;
                notice.replaceChildren();
                if (dirty) notice.append(row(caption('변경한 조건은 조회를 눌러 적용하세요.'), button('수정 취소', () => {
                    setFields(applied);
                    edited();
                    days.focus();
                })));
            }
            for (const control of pageButtons) control.disabled = pending || dirty;
        }

        function edited() {
            for (const input of [actor, path]) {
                input.removeAttribute('aria-invalid');
                input.removeAttribute('aria-describedby');
            }
            if (!pending) feedback.replaceChildren();
            updateDraft();
        }

        function show(page, filters, cursors) {
            applied = filters;
            const details = ['최근 ' + filters.days + '일', outcomes[filters.result]];
            if (filters.actor) details.push('관리자 #' + filters.actor);
            if (filters.path) details.push('경로 ' + filters.path);
            details.push((cursors.length + 1) + '페이지', page.items.length + '건');
            summary.textContent = details.join(' · ');
            pageButtons = [];
            result.replaceChildren();
            function pager(position) {
                const nav = el('nav', {class:'ops-pager studio-row', 'aria-label':'관리 이력 ' + position + ' 페이지 이동'});
                function go(label, stack) {
                    const control = el('button', {type:'button', class:'studio-btn'}, label);
                    control.onclick = () => load(filters, stack, true);
                    pageButtons.push(control);
                    nav.append(control);
                }
                if (cursors.length) go('이전 페이지', cursors.slice(0, -1));
                if (page.nextCursor) go('다음 페이지', [...cursors, page.nextCursor]);
                result.append(nav);
            }
            const paged = cursors.length || page.nextCursor;
            if (paged) pager('상단');
            result.append(page.items.length ? el('ol', {class:'ops-audits'}, page.items.map(entry))
                : el('p', {class:'ops-empty'}, '조건에 맞는 이력이 없습니다. 기간을 늘리거나 검색 조건을 초기화하세요.'));
            if (paged && page.items.length > 6) pager('하단');
        }

        async function load(filters, cursors, move = false) {
            const ticket = ++revision;
            const query = new URLSearchParams(filters);
            if (cursors.length) query.set('cursor', cursors.at(-1));
            pending = true;
            updateDraft();
            feedback.replaceChildren(caption('관리 이력을 불러오는 중…'));
            result.setAttribute('aria-busy', 'true');
            try {
                const page = await api('/admin/audits?' + query);
                if (ticket !== revision) return;
                feedback.replaceChildren();
                show(page, filters, cursors);
            } catch (error) {
                if (ticket !== revision) return;
                if (error.status === 401 || error.status === 403) {
                    pageButtons = [];
                    result.replaceChildren();
                    summary.textContent = '';
                }
                feedback.replaceChildren(row(badge('조회 실패', 'bad'), error.message,
                    button('다시 시도', () => load(filters, cursors, move))));
            } finally {
                if (ticket === revision) {
                    pending = false;
                    result.removeAttribute('aria-busy');
                    updateDraft();
                }
            }
            if (move && !dirty && summary.isConnected) {
                const target = feedback.textContent ? feedback : summary;
                target.focus({preventScroll:true});
                target.scrollIntoView?.({block:'start'});
            }
        }

        function search() {
            const id = actor.value.trim();
            const route = path.value.trim();
            edited();
            if (id && (!/^[1-9]\d{0,18}$/.test(id) || (id.length === 19 && id > '9223372036854775807'))) {
                return invalid(actor, '관리자 ID는 1 이상의 유효한 숫자로 입력하세요.');
            }
            if (/[\s?#]/.test(route)) return invalid(path, '경로는 공백이나 ? 또는 # 없이 입력하세요.');
            const filters = {days:days.value, result:outcome.value};
            if (id) filters.actor = id;
            if (route) filters.path = route;
            return load(filters, []);
        }
        function invalid(input, message) {
            revision++;
            pending = false;
            updateDraft();
            result.removeAttribute('aria-busy');
            feedback.replaceChildren(caption(message));
            input.setAttribute('aria-invalid', 'true');
            input.setAttribute('aria-describedby', 'audit-feedback');
            input.focus();
        }
        function reset() {
            setFields(defaults);
            return search();
        }
        const filters = el('form', {class:'ops-tools', role:'search', onsubmit:event => {
            event.preventDefault();
            return search();
        }}, days, outcome, actor, path, el('button', {type:'submit', class:'studio-btn primary'}, '조회'),
            button('초기화', reset));
        filters.oninput = edited;
        reset();
        return [panel(title('관리 이력'), caption('관리자 변경 요청을 최신순으로 30건씩 표시합니다. 한국 시간 기준입니다.'),
            filters, notice, feedback, summary, result)];
    };
}
