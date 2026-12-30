export function createAdminReports(window, format) {
    const {StudyClient, StudyUI, localDateTime} = window;
    const element = (tag, className, text) => StudyUI.el(tag, {class: className}, text);

    function field(title, value) {
        const pair = element('div');
        pair.append(element('dt', '', title), element('dd', '', value));
        return pair;
    }

    function card(report, action, {history = false} = {}) {
        const item = element('article', 'admin-report-item');
        const header = element('div', 'admin-report-item-header');
        const title = element('div');
        const reason = history ? format.historyReason(report) : format.reason(report);
        title.append(
            element('strong', '', `#${report.id} ${format.target(report.targetType)}`),
            element('span', '', reason)
        );
        header.append(title, action);

        const meta = element('dl', 'admin-report-meta');
        meta.append(
            field(format.targetLabel(report.targetType), report.targetId),
            field('신고자', `${report.reporterName ?? ''} (${report.reporterEmail ?? ''})`),
            field('신고일', localDateTime(report.registerTime))
        );
        if (history) {
            meta.classList.add('admin-report-history-meta');
            meta.append(field('처리 조치', format.action(report.action)),
                field('처리일', localDateTime(report.updateTime)));
        }
        item.append(header, meta, element('p', 'admin-report-description', report.description));
        if (report.snapshot) item.append(element('pre', 'admin-report-snapshot', report.snapshot));
        return item;
    }

    function createList({id, subject, empty, render}) {
        const list = window.document.getElementById(id);
        const show = message => list.replaceChildren(element('div', 'admin-report-empty', message));
        let latest = 0;

        return async function load(path) {
            const request = ++latest;
            show(subject + '을 불러오는 중입니다.');
            try {
                const data = await StudyClient.getJson('/api/admin/report/' + path);
                // A previous filter or page may finish after the current one.
                if (request !== latest) return;
                if (!Array.isArray(data.list)) {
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

    async function update({id, payload, button, failure, reload}) {
        if (button.disabled) return;
        button.disabled = true;
        try {
            await StudyClient.json('/api/admin/report/' + encodeURIComponent(id), {
                method: 'PATCH', credentials: 'include', jsonBody: payload
            }, {checkResult: true});
            await reload();
        } catch (error) {
            window.alert(error.data?.message || failure);
        } finally {
            button.disabled = false;
        }
    }

    return {card, createList, update};
}
