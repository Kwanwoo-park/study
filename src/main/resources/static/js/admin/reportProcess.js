const loadReviewingReports = AdminReports.createList({
    id: 'report-process-list',
    subject: '처리할 신고 목록',
    empty: '처리 대기 중인 접수 신고가 없습니다.',
    render: reviewingReport
});

window.addEventListener('load', () => loadReviewingReports('reviewing'));

function reviewingReport(report) {
    const state = document.createElement('span');
    state.className = 'admin-report-state';
    state.textContent = '검토 중';
    const item = AdminReports.card(report, state);
    const template = document.getElementById('report-process-template');
    const form = template.content.firstElementChild.cloneNode(true);
    form.dataset.reportId = report.id;
    form.dataset.targetType = report.targetType;
    form.dataset.targetId = report.targetId ?? '';
    configureDecision(form);
    form.addEventListener('submit', function(event) {
        event.preventDefault();
        processReport(form);
    });
    item.append(form);
    return item;
}

function configureDecision(form) {
    const {status, action, suspendedUntil, risk} = form.elements;
    const word = form.dataset.targetType === 'FORBIDDEN_WORD';
    const suspendField = form.querySelector('.temporary-suspend-field');
    const actionField = form.querySelector('.report-action-field');
    const riskField = form.querySelector('.word-risk-field');
    if (word) {
        status.querySelector('[value="RESOLVED"]').textContent = '승인 및 등록';
        actionField.remove();
        suspendField.remove();
    } else {
        riskField.remove();
        if (form.dataset.targetType === 'TEMPLATE') action.querySelector('[value="CONTENT_DELETE"]').textContent = '해당 버전의 판매 및 공유 종료';
        if (form.dataset.targetType === 'MEMBER') action.querySelector('[value="CONTENT_DELETE"]').remove();
        suspendedUntil.min = formatLocalDate(new Date());
    }

    function refresh() {
        const resolving = status.value === 'RESOLVED';
        if (word) {
            riskField.hidden = !resolving;
            risk.required = resolving;
            return;
        }
        actionField.hidden = !resolving;
        if (!resolving) action.value = 'NONE';
        const temporary = action.value === 'TEMPORARY_SUSPEND';
        suspendField.hidden = !temporary;
        suspendedUntil.required = temporary;
        if (!temporary) suspendedUntil.value = '';
    }
    status.addEventListener('change', refresh);
    if (!word) action.addEventListener('change', refresh);
    refresh();
}

function reportDecision(form) {
    const {status, action, reportMemo, suspendedUntil, risk} = form.elements;
    const payload = {status: status.value, action: 'NONE', reportMemo: reportMemo.value.trim()};
    if (payload.status !== 'RESOLVED') return payload;
    if (form.dataset.targetType === 'FORBIDDEN_WORD') {
        return {...payload, action: 'REGISTER_WORD', risk: risk.value};
    }
    return {...payload, action: action.value, suspendedUntil: toEndOfDay(suspendedUntil.value)};
}

async function processReport(form) {
    const reportId = form.dataset.reportId;
    const targetType = form.dataset.targetType;
    const targetId = form.dataset.targetId;
    const submitButton = form.querySelector('button[type="submit"]');
    const payload = reportDecision(form);

    submitButton.disabled = true;

    try {
        if (targetType !== 'TEMPLATE' && payload.status === 'RESOLVED' && payload.action === 'CONTENT_DELETE') {
            const deleted = await deleteReportedContent(targetType, targetId);
            if (!deleted) {
                return;
            }
        }

        if (await AdminReports.update(reportId, payload, '신고 처리에 실패했습니다.')) {
            await loadReviewingReports('reviewing');
        }
    } catch (error) {
        console.error(error);
        alert('신고 처리에 실패했습니다.');
    } finally {
        submitButton.disabled = false;
    }
}

function toEndOfDay(value) {
    return value ? `${value}T23:59:59` : null;
}

function formatLocalDate(date) {
    const year = date.getFullYear();
    const month = String(date.getMonth() + 1).padStart(2, '0');
    const day = String(date.getDate()).padStart(2, '0');
    return `${year}-${month}-${day}`;
}

async function deleteReportedContent(targetType, targetId) {
    if (!targetId) {
        alert('삭제할 콘텐츠 정보가 없습니다.');
        return false;
    }

    const id = encodeURIComponent(targetId);
    const endpoint = {
        BOARD: `/api/board/view/delete?id=${id}`,
        COMMENT: `/api/comment/delete?id=${id}`,
        CHAT_MESSAGE: `/api/chat/message/delete?id=${id}`,
    }[targetType];
    if (!endpoint) {
        alert('이 신고 대상은 콘텐츠 삭제를 할 수 없습니다.');
        return false;
    }
    const options = {method: 'DELETE', credentials: 'include'};
    if (targetType === 'COMMENT') {
        options.headers = {'Content-Type': 'application/json; charset=utf-8'};
        options.body = JSON.stringify({id: Number(targetId)});
    }
    const response = await fetch(endpoint, options);
    const data = await response.json();
    if (!response.ok || data.result < 0) {
        alert(data.message || '콘텐츠 삭제에 실패했습니다.');
        return false;
    }

    return true;
}
