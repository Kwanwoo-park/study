import {createAdminReports} from './report-list.mjs';

export function mountReports(window, format) {
    const {document, StudyUI} = window;
    const reports = createAdminReports(window, format);

    const historyState = {
        status: '',
        page: 0,
        size: 10
    };

    const loadHistoryPage = reports.createList({
        id: 'report-history-list',
        subject: '처리 내역',
        empty: '조건에 맞는 처리 내역이 없습니다.',
        render: historyReport
    });

    window.addEventListener('load', function() {
        document.querySelectorAll('[data-status]').forEach((button) => {
            button.addEventListener('click', function() {
                historyState.status = button.dataset.status;
                historyState.page = 0;
                updateFilterButtons();
                loadReportHistory();
            });
        });
        loadReportHistory();
    });

    async function loadReportHistory() {
        document.getElementById('report-history-pagination').replaceChildren();
        const params = new URLSearchParams({
            page: String(historyState.page),
            size: String(historyState.size)
        });
        if (historyState.status) params.set('status', historyState.status);

        const data = await loadHistoryPage('history?' + params);
        if (data) renderPagination(data.page, data.totalPages);
    }

    function historyReport(report) {
        const state = StudyUI.el('span', {
            class: 'admin-report-state admin-report-state-' + String(report.status).toLowerCase()
        }, format.status(report.status));
        const item = reports.card(report, state, {history: true});
        item.append(StudyUI.el('div', {class: 'admin-report-history-memo'},
            StudyUI.el('strong', {}, '처리 메모'), StudyUI.el('p', {}, report.reportMemo || '기록 없음')));
        return item;
    }

    function renderPagination(currentPage, totalPages) {
        const pagination = document.getElementById('report-history-pagination');
        if (totalPages <= 1) return;

        for (let page = 0; page < totalPages; page++) {
            const button = document.createElement('button');
            button.type = 'button';
            button.className = page === currentPage ? 'btn btn-primary btn-sm' : 'btn btn-outline-secondary btn-sm';
            button.textContent = String(page + 1);
            button.addEventListener('click', function() {
                historyState.page = page;
                loadReportHistory();
            });
            pagination.append(button);
        }
    }

    function updateFilterButtons() {
        document.querySelectorAll('[data-status]').forEach((button) => {
            const active = button.dataset.status === historyState.status;
            button.className = active ? 'btn btn-primary btn-sm' : 'btn btn-outline-secondary btn-sm';
        });
    }

    return {loadReportHistory, historyState};
}

if (typeof window !== 'undefined') mountReports(window, ReportFormat);
