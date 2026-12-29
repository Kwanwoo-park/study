(() => {
    const {api, el, panel, row, caption, button, select, table} = Study;
    const kinds = {
        CHAT: '예약 메시지', POST: '예약 글', MEETING: '약속 알림',
        RSVP: '미응답 알림', TASK: '그룹 기한 알림', TODO: '개인 알림'
    };
    const title = text => el('h2', {}, text);
    const empty = text => el('p', {class: 'ops-empty'}, text);
    const badge = (text, state) => el('span', {class: 'ops-badge is-' + state}, text);
    const metric = (name, value, action) => el('button', {type:'button', onclick:action},
        el('span', {}, name), el('strong', {}, value));
    const time = value => value ? value.slice(0, 16).replace('T', ' ') : '—';
    const ratio = (part, total) => total ? Math.round(100 * part / total) + '%' : '표본 없음';
    const incidents = '/admin/system/incidents';

    function delay(seconds) {
        if (seconds < 60) return seconds + '초';
        if (seconds < 3600) return Math.floor(seconds / 60) + '분 ' + seconds % 60 + '초';
        return Math.floor(seconds / 3600) + '시간 ' + Math.floor(seconds / 60) % 60 + '분';
    }

    function jump(section) {
        section.setAttribute('tabindex', '-1');
        section.focus({preventScroll:true});
        section.scrollIntoView?.({block:'start'});
    }

    function metrics({waiting, failures, checks}, showQueue, errors, quality) {
        return el('div', {class: 'ops-metrics'},
            metric('최장 지연', waiting.length ? delay(waiting[0].seconds) : '—', () => showQueue('')),
            metric('작업 실패', waiting.filter(item => item.failed).length + '건', () => showQueue('failed')),
            metric('반복 장애', failures.length + '그룹', () => jump(errors)),
            metric('데이터 이상', Object.values(checks).filter(count => count > 0).length + '개 항목', () => jump(quality)));
    }

    function repeated(failures) {
        const rows = failures.map(item => {
            const group = item.status >= 500 ? '5xx' : '4xx';
            const link = el('a', {href: incidents + '?status=' + group, 'aria-label': item.status + ' · ' + group + ' 장애 로그'},
                badge(item.status, group === '5xx' ? 'bad' : 'warn'));
            return [item.method + ' ' + item.path, link, item.type, item.count, time(item.first), time(item.last)];
        });
        return panel(row(title('반복 장애'), el('a', {href: incidents}, '장애 로그 보기')),
            caption('미확인 장애 중 요청·상태 코드·분류가 같은 기록이 2회 이상 발생한 최근 30개 그룹입니다.'),
            rows.length ? table(['요청', '코드', '분류', '발생 횟수', '최초', '최근'], rows)
                : empty('반복된 미확인 장애가 없습니다.'));
    }

    function dataChecks(checks, usage) {
        const rows = Object.entries(checks).sort((a, b) => b[1] - a[1])
            .map(([name, count]) => [name, count ? badge(count + '건', 'warn') : '0건']);
        return el('div', {class: 'studio-grid'},
            panel(title('데이터 점검'), table(['확인 항목', '건수'], rows)),
            panel(title('협업 이용 현황'),
                row('모임 응답률 ' + ratio(usage['모임 응답'], usage['모임 응답 대상']),
                    '그룹 완료율 ' + ratio(usage['완료한 그룹 할 일'], usage['전체 그룹 할 일']),
                    '회의록 기한 내 완료율 ' + ratio(usage['기한 내 완료'], usage['기한 지난 회의록 할 일'])),
                table(['현재 남아 있는 데이터', '건수'], Object.entries(usage))));
    }

    // 탭을 나갔다 돌아와도 진행 중인 요청이 끝난 뒤에만 다음 목록을 읽는다.
    let pendingRetry;
    async function retry(item, label) {
        try {
            await api('/admin/review/' + item.kind + '/' + encodeURIComponent(item.id), 'POST');
            return badge(label + ' 재시도 요청을 처리했습니다.', 'good');
        } catch (error) {
            return badge(label + ' 재시도 실패 · ' + error.message, 'bad');
        } finally {
            pendingRetry = null;
        }
    }

    window.adminWorkReview = () => {
        const kind = select('작업 유형', [['', '모든 유형'], ...Object.entries(kinds)], '');
        const state = select('작업 상태', [['', '모든 상태'], ['failed', '실패만'], ['waiting', '대기만']], '');
        const refresh = el('button', {type: 'button', class: 'studio-btn', onclick: load}, '새로고침');
        const summary = el('div');
        const result = el('div', {role: 'status'});
        const body = el('div');
        const queue = el('div');
        let waiting = [];
        const pageSize = 10;
        let offset = 0;

        function draw() {
            const items = waiting.filter(item => (!kind.value || item.kind === kind.value)
                && (!state.value || item.failed === (state.value === 'failed')));
            offset = Math.min(offset, Math.max(0, Math.ceil(items.length / pageSize) - 1) * pageSize);
            const rows = items.slice(offset, offset + pageSize).map(item => {
                const label = kinds[item.kind] + ' #' + item.id;
                const control = button('재시도', () => {
                    if (refresh.disabled || pendingRetry || !waiting.includes(item)) return;
                    if (!confirm(label + ' 한 건을 지금 다시 실행할까요?')) return;
                    pendingRetry = retry(item, label);
                    return load();
                });
                control.setAttribute('aria-label', label + ' 재시도');
                return [kinds[item.kind], item.id, time(item.due), item.failed ? badge('실패', 'bad') : badge('대기', 'warn'),
                    delay(item.seconds), control];
            });
            function page(step) {
                offset += step * pageSize;
                draw();
                jump(queue);
            }
            const total = items.length;
            const range = total > pageSize ? ' · ' + (offset + 1) + '–' + (offset + rows.length) + '번째' : '';
            queue.replaceChildren(caption('조회한 ' + waiting.length + '건 중 ' + total + '건 일치' + range),
                rows.length ? table(['유형', 'ID', '예정', '상태', '경과', '처리'], rows)
                    : empty(waiting.length ? '조건에 맞는 작업이 없습니다.' : '대기 또는 실패한 작업이 없습니다.'));
            if (total > pageSize) queue.append(row(
                offset > 0 && button('이전 10건', () => page(-1)),
                caption((offset / pageSize + 1) + ' / ' + Math.ceil(total / pageSize)),
                offset + pageSize < total && button('다음 10건', () => page(1))));
        }
        kind.onchange = state.onchange = () => { offset = 0; draw(); };

        async function load() {
            if (refresh.disabled) return;
            refresh.disabled = true;
            summary.replaceChildren();
            result.replaceChildren();
            body.replaceChildren(empty(pendingRetry ? '작업을 재시도하고 있습니다…' : '운영 정보를 조회하고 있습니다…'));
            try {
                if (pendingRetry) {
                    result.replaceChildren(await pendingRetry);
                    if (!body.isConnected) return;
                }
                const data = await api('/admin/review');
                waiting = data.waiting;
                draw();
                const tasks = panel(title('대기·실패 작업'), el('div', {class: 'ops-tools'}, kind, state), queue);
                const errors = repeated(data.failures);
                const quality = dataChecks(data.checks, data.usage);
                summary.replaceChildren(metrics(data, filter => {
                    kind.value = '';
                    state.value = filter;
                    offset = 0;
                    draw();
                    jump(tasks);
                }, errors, quality));
                body.replaceChildren(tasks, errors, quality);
            } catch (error) {
                body.replaceChildren(panel(badge('조회 실패', 'bad'), ' ' + error.message));
            } finally {
                refresh.disabled = false;
            }
        }
        load();
        return [panel(row(title('운영 점검'), refresh), result, summary,
            caption('요약을 누르면 해당 목록으로 이동합니다. 작업 유형별로 오래된 순서로 최대 20건씩 집계합니다. 한국 시간 기준입니다.')), body];
    };
})();
