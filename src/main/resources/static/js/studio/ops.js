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

    window.studyOps = async function() {
        const data = await api('/admin/ops');
        const alerts = panel(row(title('운영 경보'), button('새로고침', () => location.reload())),
            data.alerts.length ? data.alerts.join(' · ') : '현재 감지된 경보가 없어요.');
        const routes = data.routes.map(r => [r.route, r.calls, r.averageMs, r.p95, r.p99, r.failed, r.limited]);
        const builds = data.builds.map(b => [b.label, at(b.at), b.amount, b.latency, b.errors, (100*b.errors/Math.max(1,b.amount)).toFixed(2)+'%']);
        const audits = data.audits.map(a => [at(a.at), a.actor, a.label, a.amount]);
        return [
            alerts,
            ...window.studyDiagnostics(),
            audience(data.audience),
            panel(title('기능 관리'), row(Object.entries(data.flags).map(feature))),
            panel(title('최근 15분 API'), caption('응답 시간은 밀리초 기준이에요.'), table(['경로','호출','평균','p95','p99','5xx','429'], routes)),
            panel(title('배포별 비교'), table(['버전','시작','호출','평균 ms','5xx','실패율'], builds)),
            database(data),
            panel(title('최근 관리 작업'), table(['시각','관리자 ID','요청','결과'], audits))
        ];
    };
})();
