import {createAdminReports} from './report-list.mjs';

export function mountReports(window, format) {
    const {StudyUI} = window;
    const reports = createAdminReports(window, format);

    const loadPendingReports = reports.createList({
        id: 'report-list',
        subject: '신고 목록',
        empty: '접수 대기 중인 신고가 없습니다.',
        render(report) {
            const button = StudyUI.el('button', {
                type: 'button', class: 'btn btn-success btn-sm',
                onclick: () => reports.update({
                    id: report.id, button,
                    payload: {status: 'REVIEWING', action: 'NONE', reportMemo: '신고 접수'},
                    failure: '신고 접수에 실패했습니다.',
                    reload: () => loadPendingReports('pending')
                })
            }, '접수');
            return reports.card(report, button);
        }
    });

    window.addEventListener('load', () => loadPendingReports('pending'));
}

if (typeof window !== 'undefined') mountReports(window, ReportFormat);
