window.addEventListener('DOMContentLoaded', () => {
    const {el, stamp} = StudyUI;
    const status = document.getElementById('dashboard-status');
    const refresh = document.getElementById('dashboard-refresh');
    const actions = document.getElementById('dashboard-actions');
    const lists = document.getElementById('dashboard-lists');
    const reports = document.getElementById('recent-report-list');
    const incidents = document.getElementById('recent-incident-list');
    const clock = new Intl.DateTimeFormat('ko-KR', {
        timeZone: 'Asia/Seoul', hour: '2-digit', minute: '2-digit', second: '2-digit', hourCycle: 'h23'
    });

    function renderActions(data) {
        const items = [
            ['미확인 장애', data.unacknowledged, '건', '/admin/system/incidents?status=pending', 'danger'],
            ['접수 대기 신고', data.pendingReports, '건', '/admin/report', 'warning'],
            ['로그인 일시 잠금', data.loginLocks, '개 계정', '/admin/login-security', 'warning'],
            ['최근 실행 실패', data.failedJobs, '개 작업', '/admin/operations#jobs/failed', 'danger']
        ];
        const links = items.filter(([, count]) => count !== 0).map(([label, count, unit, href, tone]) =>
            el('a', {href, class: 'dashboard-action', 'data-tone': tone},
                el('span', {}, label),
                el('strong', {}, count == null ? '확인 불가' : count.toLocaleString('ko-KR') + unit)));
        actions.replaceChildren(...(links.length ? links :
            [el('p', {class: 'dashboard-ok'}, '현재 조치가 필요한 항목이 없습니다.')]));
    }

    function entry(href, tag, title, detail, time) {
        return el('li', {}, el('a', {href},
            el('span', {class: 'dashboard-tag'}, tag),
            el('span', {class: 'dashboard-entry'},
                el('strong', {}, title),
                el('span', {}, detail, el('time', {datetime: time}, stamp(time))))));
    }

    function renderList(list, rows, item, empty) {
        list.replaceChildren(...(rows.length ? rows.slice(0, 5).map(item) :
            [el('li', {class: 'dashboard-empty'}, empty)]));
    }

    async function load() {
        if (refresh.disabled) return;
        refresh.disabled = true;
        status.textContent = '조회 중…';
        try {
            const data = await readJson('/api/admin/dashboard');
            renderActions(data);
            renderList(reports, data.reports, report => entry(
                '/admin/report#report-' + encodeURIComponent(report.id),
                ReportFormat.target(report.targetType), ReportFormat.reason({reason: report.reason}),
                '신고 #' + report.id, report.registerTime), '접수 대기 중인 신고가 없습니다.');
            renderList(incidents, data.incidents, incident => entry(
                '/admin/system/incidents?id=' + encodeURIComponent(incident.id),
                'HTTP ' + incident.httpStatus, incident.requestMethod + ' ' + incident.requestPath,
                incident.occurrenceCount.toLocaleString('ko-KR') + '회 발생', incident.occurredAt),
                '미확인 장애가 없습니다.');
            lists.hidden = !data.reports.length && !data.incidents.length;
            status.textContent = clock.format() + ' 조회';
            refresh.textContent = '새로고침';
        } catch (error) {
            reports.replaceChildren();
            incidents.replaceChildren();
            actions.replaceChildren();
            lists.hidden = true;
            status.textContent = error.status === 401 || error.status === 403
                ? '관리자 로그인을 확인해 주세요.' : '조치 내역을 불러오지 못했습니다.';
            refresh.textContent = '다시 시도';
        } finally {
            refresh.disabled = false;
        }
    }

    refresh.addEventListener('click', load);
    window.addEventListener('pageshow', event => { if (event.persisted) load(); });
    return load();
});

function formatBytes(bytes) {
    const units = ['B', 'KB', 'MB', 'GB', 'TB'];
    let value = Number(bytes || 0);
    let unitIndex = 0;

    while (value >= 1024 && unitIndex < units.length - 1) {
        value /= 1024;
        unitIndex += 1;
    }

    return value.toFixed(value >= 10 || unitIndex === 0 ? 0 : 1) + units[unitIndex];
}
