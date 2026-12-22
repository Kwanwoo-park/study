(() => {
    const {api, el, row, panel, button, caption, table} = Study;
    const title = name => el('h2', {}, name);
    const at = stamp => stamp.slice(0, 16).replace('T', ' ');
    const labels = {cinema:'상영회', club:'옥상 클럽 전체', videos:'영상 기록·참여', groups:'그룹 할 일·고정', sharing:'메모 폴더·공유'};

    function audience(stats) {
        const usage = Object.entries(stats.usage).map(([name, percent]) => caption(name+' '+percent+'%'));
        return panel(title('활성 회원'),
            row('오늘 '+stats.dau+'명', '7일 '+stats.wau+'명', '30일 '+stats.mau+'명', '전일 대비 재방문 '+stats.returning+'%'),
            caption('이번 기동 이후 오늘의 기능별 이용 비율'), row(usage));
    }

    function feature([name, enabled]) {
        const label = () => labels[name]+' · '+(enabled ? '사용 중' : '중지됨');
        return button(label(), async control => {
            if (!confirm(labels[name]+' 기능을 '+(enabled ? '중지' : '재개')+'할까요?')) return;
            await api('/admin/flags/'+name+'?enabled='+!enabled, 'PUT');
            enabled = !enabled;
            control.textContent = label();
            control.classList.toggle('primary', enabled);
        }, enabled ? 'primary' : '');
    }

    function database({pool, sizes, slow}) {
        const points = [...sizes].reverse();
        const largest = Math.max(1, ...points.map(s => s.amount));
        const sizeText = s => at(s.at)+' · '+(s.amount/1048576).toFixed(1)+' MB';
        const bars = points.map(s => el('span', {title:sizeText(s), style:'height:'+Math.max(1, 100*s.amount/largest)+'%'}));
        const connections = pool ? row('연결 '+pool.active+'/'+pool.max, '유휴 '+pool.idle, '대기 '+pool.waiting) : caption('연결 풀 정보 없음');
        const queries = slow ? table(['쿼리 형식','호출','평균 ms'], slow.map(q => [q.query, q.calls, q.averageMs]))
            : caption('MySQL 성능 통계를 읽을 수 없어요.');
        return panel(title('데이터베이스'), connections, caption(points.length ? sizeText(points.at(-1)) : '용량 표본 없음'),
            el('div', {class:'ops-bars'}, bars), title('평균 100ms 이상 쿼리'), queries);
    }

    function maintenance(plan) {
        const start=Study.field('점검 시작',{type:'datetime-local',value:plan.start?.slice(0,16)});
        const end=Study.field('종료',{type:'datetime-local',value:plan.end?.slice(0,16)});
        const message=Study.field('점검 안내',{value:plan.message,maxlength:200});
        return panel(title(plan.active?'점검 중':plan.end?'예약된 점검':'점검 예약'),
            caption('한국 시간 기준 · 점검 중 일반 회원의 변경 요청과 채팅 전송을 일시 중지합니다.'),
            row(message,start,end,button('예약 저장',async()=>{
                if(!confirm('회원에게 점검 일정을 알리고 지정 시각에 쓰기를 중지할까요?')) return;
                await api('/admin/maintenance','PUT',{message:message.value,start:start.value,end:end.value});location.reload();
            }),plan.end&&button('예약 취소 · 점검 종료',async()=>{
                await api('/admin/maintenance','DELETE');location.reload();
            })));
    }
    function review() {
        const body=el('div');
        const kinds={CHAT:'예약 메시지',POST:'예약 글',MEETING:'약속 알림',RSVP:'미응답 알림',TASK:'그룹 기한 알림',TODO:'개인 알림'};
        const ratio=(a,b)=>b?Math.round(100*a/b)+'%':'표본 없음';
        async function load() {
            const {waiting,checks,failures,usage:u}=await api('/admin/review');
            const queue=waiting.map(w=>[kinds[w.kind],w.id,at(w.due),w.failed?'실패':'대기',w.seconds+'초',
                button('재시도',async()=>{
                    if(!confirm(kinds[w.kind]+' 한 건을 지금 재시도할까요?'))return;
                    try {await api('/admin/review/'+w.kind+'/'+w.id,'POST');} finally {await load();}
                })]);
            body.replaceChildren(title('대기 · 실패 항목'),caption('유형별 오래된 순 20건 · 최장 대기 '+(waiting[0]?.seconds||0)+'초'),
                queue.length?table(['유형','ID','예정','상태','경과','처리'],queue):caption('대기 중인 항목이 없습니다.'),
                title('반복된 미해결 오류'),table(['요청','코드','분류','건수','최초','최근'],
                    failures.map(f=>[f.method+' '+f.path,f.status,f.type,f.count,at(f.first),at(f.last)])),
                title('데이터 점검'),table(['확인 항목','건수'],Object.entries(checks)),
                title('협업 이용 현황'),row('모임 응답률 '+ratio(u['모임 응답'],u['모임 응답 대상']),
                    '그룹 완료율 '+ratio(u['완료한 그룹 할 일'],u['전체 그룹 할 일']),
                    '회의록 기한 내 완료율 '+ratio(u['기한 내 완료'],u['기한 지난 회의록 할 일'])),
                table(['누적 · 현재 남아 있는 데이터','건수'],Object.entries(u)));
        }
        return panel(row(title('운영 점검'),button('조회 · 새로고침',load)),body);
    }

    function overview(data) {
        const alerts = panel(row(title('운영 경보'), button('새로고침', render)),
            data.alerts.length ? data.alerts.join(' · ') : '현재 감지된 경보가 없어요.');
        const audits = data.audits.map(a => [at(a.at), a.actor, a.label, a.amount]);
        return [
            alerts, panel(title('기능 관리'), row(Object.entries(data.flags).map(feature))),
            maintenance(data.maintenance), review(), audience(data.audience),
            panel(title('최근 관리 작업'), table(['시각','관리자 ID','요청','결과'], audits))
        ];
    }

    function performance(data) {
        const routes = data.routes.map(r => [r.route, r.calls, r.averageMs, r.p95, r.p99, r.failed, r.limited]);
        const builds = data.builds.map(b => [b.label, at(b.at), b.amount, b.latency, b.errors, (100*b.errors/Math.max(1,b.amount)).toFixed(2)+'%',b.peakHeap?Math.round(b.peakHeap/1048576)+' MB':'—']);
        return [
            panel(title('최근 15분 API'), caption('응답 시간은 밀리초 기준이에요.'), table(['경로','호출','평균','p95','p99','5xx','429'], routes)),
            panel(title('배포별 비교'), table(['버전','시작','호출','평균 ms','5xx','실패율','최대 힙 표본'], builds)),
            panel(title('검색 범위별 처리 시간'),table(['범위','호출','평균 ms'],data.search.map(s=>[s.scope,s.calls,s.averageMs.toFixed(1)]))),
            database(data)
        ];
    }

    const root = document.getElementById('admin-operations');
    const links = document.querySelectorAll('.admin-ops-links a');
    const pages = {
        overview: async () => overview(await api('/admin/ops')),
        performance: async () => performance(await api('/admin/ops')),
        resources: () => [window.adminDiagnostics.resources()],
        jobs: () => [window.adminDiagnostics.jobs()],
        traces: () => [window.adminDiagnostics.traces()]
    };
    let revision = 0;
    async function render() {
        const requested = location.hash.slice(1) || (new URLSearchParams(location.search).has('trace') ? 'traces' : '');
        const tab = Object.hasOwn(pages, requested) ? requested : 'overview';
        const ticket = ++revision;
        for (const link of links) {
            if (link.hash === '#' + tab) link.setAttribute('aria-current', 'page');
            else link.removeAttribute('aria-current');
        }
        root.textContent = '불러오는 중…';
        try {
            const nodes = await pages[tab]();
            if (ticket === revision) root.replaceChildren(...nodes);
        } catch (error) {
            if (ticket === revision) root.replaceChildren(panel(error.message, button('다시 시도', render)));
        }
    }
    window.addEventListener('hashchange', render);
    render();
})();
