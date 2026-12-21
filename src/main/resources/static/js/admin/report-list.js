const AdminReports = (() => {
    function element(tag, className, text) {
        const node = document.createElement(tag);
        if (className) node.className = className;
        if (text != null) node.textContent = text;
        return node;
    }

    function field(title, value) {
        const pair = element('div');
        pair.append(element('dt', '', title), element('dd', '', value));
        return pair;
    }

    function card(report, action, {history = false} = {}) {
        const item = element('article', 'admin-report-item');
        const header = element('div', 'admin-report-item-header');
        const title = element('div');
        const reason = history ? ReportFormat.historyReason(report) : ReportFormat.reason(report);
        title.append(
            element('strong', '', `#${report.id} ${ReportFormat.target(report.targetType)}`),
            element('span', '', reason)
        );
        header.append(title, action);

        const meta = element('dl', 'admin-report-meta');
        meta.append(
            field(ReportFormat.targetLabel(report.targetType), report.targetId),
            field('신고자', `${report.reporterName ?? ''} (${report.reporterEmail ?? ''})`),
            field('신고일', localDateTime(report.registerTime))
        );
        if (history) {
            meta.classList.add('admin-report-history-meta');
            meta.append(field('처리 조치', ReportFormat.action(report.action)),
                field('처리일', localDateTime(report.updateTime)));
        }
        item.append(header, meta, element('p', 'admin-report-description', report.description));
        if (report.snapshot) item.append(element('pre', 'admin-report-snapshot', report.snapshot));
        return item;
    }

    function createList({id, subject, empty, render}) {
        const list = document.getElementById(id);
        const show = message => list.replaceChildren(element('div', 'admin-report-empty', message));
        let latest = 0;

        return async function load(path) {
            const request = ++latest;
            show(subject + '을 불러오는 중입니다.');
            try {
                const response = await fetch('/api/admin/report/' + path, {credentials: 'include'});
                const data = await response.json();
                // A previous filter or page may finish after the current one.
                if (request !== latest) return;
                if (!response.ok || data.result < 0 || !Array.isArray(data.list)) {
                    throw new Error(data.message || '신고 조회 실패');
                }
                if (!data.list.length) show(empty);
                else list.replaceChildren(...data.list.map(render));
                return data;
            } catch (error) {
                if (request !== latest) return;
                console.error(error);
                show(subject + '을 불러오지 못했습니다.');
            }
        };
    }

    async function update(id, payload, failureMessage) {
        const response = await fetch('/api/admin/report/' + encodeURIComponent(id), {
            method: 'PATCH',
            headers: {'Content-Type': 'application/json; charset=utf-8'},
            credentials: 'include',
            body: JSON.stringify(payload)
        });
        const data = await response.json();
        if (!response.ok || data.result < 0) {
            alert(data.message || failureMessage);
            return false;
        }
        return true;
    }

    return {card, createList, update};
})();
