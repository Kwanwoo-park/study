(() => {
    const {api, el, row, panel, button, field, select, caption, table} = Study;
    const title = name => el('h2', {}, name);
    const at = stamp => stamp.slice(0, 19).replace('T', ' ');
    const mb = bytes => (bytes / 1048576).toFixed(1) + ' MB';
    const empty = message => el('p', {class:'ops-empty'}, message);
    const dataTable = (columns, items) => items.length ? table(columns, items) : empty('조회된 데이터가 없습니다.');
    const metrics = pairs => el('div', {class:'ops-metrics'}, pairs.map(([name, value]) =>
        el('div', {}, el('span', {}, name), el('strong', {}, value))));
    const count = (value, tone) => value ? el('span', {class:'ops-badge is-' + tone}, value) : '0';
    const areaNames = {chat:'채팅', board:'게시글', todo:'할 일', memos:'메모', organizer:'일정', diary:'일기',
        comment:'댓글', favorite:'좋아요', reply:'답글', collection:'보관함', playground:'놀이터', recommendation:'추천 영상',
        account:'계좌', studio:'작업실', saved:'저장한 글', member:'회원', memo:'메모', video:'영상', all:'전체'};
    const area = key => areaNames[key.toLowerCase()] || key;

    // Refresh only the data. The filters and their focus stay in place while the request runs.
    async function statistics(path, heading, content, update) {
        const message = el('div', {role:'status'});
        const details = el('div');
        const main = el('div', {}, ...content);
        let hasResults = true;
        const refresh = button('새로고침', async control => {
            control.textContent = '갱신 중…';
            try {
                const data = await api(path);
                if (!details.isConnected) return;
                details.replaceChildren(...update(data));
                if (!hasResults) main.replaceChildren(...content);
                hasResults = true;
                message.replaceChildren(caption('최신 정보를 불러왔습니다.'));
            } catch (error) {
                if (error.status === 401 || error.status === 403) {
                    hasResults = false;
                    main.replaceChildren();
                    details.replaceChildren();
                }
                message.replaceChildren(el('span', {class:'ops-badge is-warn'}, hasResults ? '이전 결과 표시 중' : '조회 실패'),
                    ' ', caption(error.message));
                control.textContent = '다시 시도';
                return;
            }
            control.textContent = '새로고침';
        });
        details.replaceChildren(...update(await api(path)));
        return [panel(row(title(heading), refresh), message, main), details];
    }

    function database({pool, sizes, slow}) {
        const points = [...sizes].reverse();
        const largest = Math.max(1, ...points.map(s => s.amount));
        const sizeText = s => at(s.at) + ' · ' + mb(s.amount);
        const bars = points.map(s => el('span', {title:sizeText(s), style:'height:' + Math.max(1, 100 * s.amount / largest) + '%'}));
        const connections = pool ? metrics([['연결 사용', pool.active + ' / ' + pool.max], ['유휴 연결', pool.idle],
            ['연결 대기', pool.waiting], ['최근 용량', points.length ? mb(points.at(-1).amount) : '—']]) : caption('연결 풀 정보 없음');
        const queries = !slow ? empty('MySQL 성능 통계를 읽을 수 없습니다.')
            : slow.length ? table(['쿼리 형식','호출','평균 ms'], slow.map(q => [q.query, q.calls, q.averageMs]))
            : empty('평균 100ms 이상인 쿼리가 없습니다.');
        return panel(title('데이터베이스'), connections,
            points.length ? caption('DB 용량 · ' + sizeText(points[0]) + ' → ' + sizeText(points.at(-1))) : caption('용량 표본 없음'),
            points.length > 0 && el('div', {class:'ops-bars', 'aria-hidden':'true'}, bars),
            el('h3', {}, '평균 100ms 이상 쿼리'), queries);
    }

    function performance() {
        const summary = el('div');
        const list = el('div');
        const search = field('API 경로 검색', {type:'search', placeholder:'경로 또는 요청 방식 검색', autocomplete:'off'});
        const filter = select('응답 구분', [['','전체 응답'],['failed','5xx 발생'],['limited','429 발생']], '');
        const order = select('정렬 기준', [['calls','호출 많은 순'],['p95','p95 높은 순'],['p99','p99 높은 순'],
            ['averageMs','평균 응답 느린 순'],['failed','5xx 많은 순'],['limited','429 많은 순']], 'calls');
        let routes = [];
        function draw() {
            const query = search.value.trim().toLowerCase();
            const sort = order.value || 'calls';
            const matches = routes.filter(item => item.route.toLowerCase().includes(query)
                && (!filter.value || item[filter.value] > 0)).sort((a,b) => b[sort] - a[sort] || b.calls - a.calls);
            const rows = matches.map(r => [r.route, r.calls, r.averageMs, r.p95, r.p99, count(r.failed, 'bad'), count(r.limited, 'warn')]);
            list.replaceChildren(caption('전체 ' + routes.length + '개 경로 중 ' + matches.length + '개 표시 · 응답 시간 단위 ms'),
                rows.length ? table(['경로','호출','평균','p95','p99','5xx','429'], rows)
                    : empty(routes.length ? '조건에 맞는 API가 없습니다. 검색어나 응답 구분을 바꿔 보세요.' : '최근 15분 동안 기록된 API 호출이 없습니다.'));
        }
        search.oninput = filter.onchange = order.onchange = draw;
        const filters = el('div', {class:'ops-tools'}, search, filter, order, button('필터 초기화', () => {
            search.value = filter.value = '';
            order.value = 'calls';
            draw();
            search.focus();
        }));
        const help = el('details', {}, el('summary', {}, 'p95와 p99 읽는 법'),
            caption('요청을 빠른 순으로 정렬했을 때 95%와 99% 지점의 응답 시간입니다. 예를 들어 p95가 200ms면 약 95%가 200ms 안에 처리됐다는 뜻입니다.'));
        return statistics('/admin/ops/performance', '최근 15분 API', [summary, help, filters, list], data => {
            const details = performanceDetails(data);
            const total = key => data.routes.reduce((sum, route) => sum + route[key], 0);
            summary.replaceChildren(caption(at(data.at) + ' 조회 · 한국 시간 · 현재 서버의 전체 경로 기준'),
                metrics([['전체 호출', total('calls')], ['서버 오류 5xx', total('failed')], ['요청 제한 429', total('limited')]]));
            routes = data.routes;
            draw();
            return details;
        });
    }

    function performanceDetails(data) {
        const builds = data.builds.map(b => [b.label, at(b.at), b.amount, b.latency, b.errors,
            b.amount ? (100 * b.errors / b.amount).toFixed(2) + '%' : '—', b.peakHeap ? mb(b.peakHeap) : '—']);
        return [database(data),
            panel(title('배포별 비교'), dataTable(['버전','시작','호출','평균 ms','5xx','실패율','최대 힙 표본'], builds)),
            panel(title('검색 범위별 처리 시간'), dataTable(['범위','호출','평균 ms'],
                data.search.map(s => [area(s.scope), s.calls, s.averageMs.toFixed(1)])))];
    }

    function usage() {
        const audience = el('div');
        return statistics('/admin/ops/usage', '활성 회원', [audience], data => {
            const details = chatDetails(data.chatClients);
            const stats = data.audience;
            const feature = Object.entries(stats.usage).sort((a, b) => b[1] - a[1]).map(([name, percent]) => [area(name), percent + '%']);
            audience.replaceChildren(metrics([['오늘',stats.dau + '명'],['7일',stats.wau + '명'],['30일',stats.mau + '명'],['전날 이용자 중 재방문',stats.returning + '%']]),
                caption('오늘 이 서버에서 활동한 회원 중 각 기능을 이용한 비율입니다. 서버를 재시작하면 집계가 다시 시작됩니다.'),
                dataTable(['기능','이용 비율'], feature));
            return details;
        });
    }

    function chatDetails(chat) {
        const decimal = value => value == null ? '—' : Number(value).toFixed(1);
        const issues = {SYNC:'동기화',CALL:'통화',UPLOAD:'업로드',NOTIFICATION:'알림',LOGIN:'로그인'};
        const outcomes = {INVITED:'수신 중',DIALING:'발신 중',ACTIVE:'통화 중',MISSED:'부재중',ENDED:'종료',
            REJECTED:'거절',CANCELED:'발신 취소',DISCONNECTED:'연결 끊김',UNANSWERED:'응답 없음',FAILED:'실패'};
        return [panel(title('채팅·통화'), caption('현재 보관 중인 첨부파일 ' + chat.files.files + '개 · ' + mb(chat.files.retained_bytes)),
                el('h3', {}, '최근 24시간 통화 참여'),
                dataTable(['상태','참여','복구','이어받기','평균 왕복 시간 (ms)','평균 손실률 (%)'],
                    chat.calls.map(c => [outcomes[c.outcome] || c.outcome, c.participants, c.recoveries, c.transfers,
                        decimal(c.mean_rtt), decimal(c.mean_loss)]))),
            el('div', {class:'studio-grid'},
                panel(title('최근 24시간 오류 신고'), caption('신고 건수 상위 50개 조합'),
                    dataTable(['분류','플랫폼','버전','신고'], chat.issues.map(i => [issues[i.category] || i.category, i.platform, i.app_version, i.reports]))),
                panel(title('최근 24시간 접속 기기'), caption('기기 수 상위 50개 조합'),
                    dataTable(['플랫폼','버전','기기'], chat.clients.map(c => [c.platform, c.app_version, c.clients]))))];
    }

    window.adminStatistics = {performance, usage};
})();
