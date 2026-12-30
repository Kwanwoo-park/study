import {messageFor} from '../core/forms.mjs';
import {renderPager} from '../core/pagination.mjs';

const list = document.getElementById('myReportList');
const setMessage = messageFor(document.getElementById('myReportMessage'));
const pagination = document.getElementById('myReportPagination');
const refreshButton = document.getElementById('refreshReportsButton');
const pageSize = 10;
let currentPage = 0;
let loading = false;

refreshButton.addEventListener('click', () => loadReports(currentPage));

loadReports(0);

async function requestReport(path, fallback, options = {}) {
    try {
        const response = await StudyClient.request(path, {credentials: 'include', ...options});
        const data = await response.json().catch(() => ({}));
        if (response.status === 401) {
            window.location.href = '/member/login?error=true&exception=Not Found&url=/report/my';
            return null;
        }
        if (!response.ok || data.result < 0) {
            setMessage(data.message || fallback, 'error');
            return null;
        }
        return data;
    } catch (error) {
        console.error(error);
        setMessage(fallback, 'error');
    }
    return null;
}

async function loadReports(page) {
    if (loading) return;
    loading = true;
    currentPage = Math.max(Number(page) || 0, 0);
    setMessage('신고 내역을 불러오는 중입니다.', '');
    list.innerHTML = '';
    pagination.innerHTML = '';

    const fallback = '신고 내역을 불러오지 못했습니다.';
    try {
        const path = `/api/report/my?page=${currentPage}&size=${pageSize}`;
        const data = await requestReport(path, fallback);
        if (!data) return;

        renderReports(data.list);
        if (data.totalPages > 1) {
            renderPager(pagination, data, loadReports, {compact: true, infoClass: 'report-page-info'});
        }
        setMessage('', '');
    } catch (error) {
        console.error(error);
        setMessage(fallback, 'error');
    } finally {
        loading = false;
    }
}

function renderReports(reports) {
    list.innerHTML = '';

    if (reports.length === 0) {
        list.innerHTML = '<div class="report-empty">제출한 신고 내역이 없습니다.</div>';
        return;
    }

    reports.forEach(function(report) {
        const item = document.createElement('article');
        item.className = 'report-item';

        const canCancel = report.status === 'PENDING';
        item.innerHTML = `
            <div class="report-item-header">
                <div>
                    <strong>#${escapeHtml(report.id)} ${escapeHtml(ReportFormat.target(report.targetType))}</strong>
                    <span class="report-status ${getStatusClass(report.status)}">${escapeHtml(ReportFormat.status(report.status))}</span>
                </div>
                ${canCancel ? `<button type="button" class="btn btn-outline-danger btn-sm report-cancel-button" data-report-id="${escapeHtml(report.id)}">취소</button>` : ''}
            </div>
            <dl class="report-meta">
                <div>
                    <dt>${ReportFormat.targetLabel(report.targetType)}</dt>
                    <dd>${escapeHtml(report.targetId)}</dd>
                </div>
                <div>
                    <dt>신고 사유</dt>
                    <dd>${escapeHtml(ReportFormat.reason(report))}</dd>
                </div>
                <div>
                    <dt>신고일</dt>
                    <dd>${formatDateTime(report.registerTime)}</dd>
                </div>
                <div>
                    <dt>처리 결과</dt>
                    <dd>${escapeHtml(ReportFormat.action(report.action))}</dd>
                </div>
            </dl>
            <p class="report-item-description">${escapeHtml(report.description)}</p>
            ${report.reportMemo ? `<p class="report-item-memo">${escapeHtml(report.reportMemo)}</p>` : ''}
        `;

        const cancelButton = item.querySelector('.report-cancel-button');
        if (cancelButton) {
            cancelButton.addEventListener('click', function() {
                cancelReport(cancelButton.dataset.reportId, cancelButton);
            });
        }

        list.append(item);
    });
}

async function cancelReport(reportId, button) {
    if (!reportId || !confirm('아직 처리되지 않은 신고를 취소할까요?')) return;

    button.disabled = true;
    setMessage('신고를 취소하는 중입니다.', '');

    const path = `/api/report/${encodeURIComponent(reportId)}/cancel`;
    const result = await requestReport(path, '신고 취소에 실패했습니다.', {
        method: 'PATCH',
        headers: {'Content-Type': 'application/json; charset=utf-8'}
    });
    if (!result) {
        button.disabled = false;
        return;
    }

    await loadReports(currentPage);
    setMessage('신고가 취소되었습니다.', 'success');
}

function formatDateTime(value) {
    return escapeHtml(localDateTime(value, {
        year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit'
    }));
}

function getStatusClass(value) {
    const classes = {
        PENDING: 'pending',
        REVIEWING: 'reviewing',
        RESOLVED: 'resolved',
        REJECTED: 'rejected',
        CANCELED: 'canceled'
    };
    return classes[value] || '';
}
