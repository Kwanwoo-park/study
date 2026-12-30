import {createAdminReports} from './report-list.mjs';

export function mountReports(window, format) {
    const {StudyUI} = window;
    const reports = createAdminReports(window, format);

    const loadReviewingReports = reports.createList({
        id: 'report-process-list',
        subject: '처리할 신고 목록',
        empty: '처리 대기 중인 접수 신고가 없습니다.',
        render: reviewingReport
    });

    window.addEventListener('load', () => loadReviewingReports('reviewing'));

    function reviewingReport(report) {
        const state = StudyUI.el('span', {class: 'admin-report-state'}, '검토 중');
        const item = reports.card(report, state);
        const form = StudyUI.clone('report-process-template');
        form.dataset.reportId = report.id;
        form.dataset.targetType = report.targetType;
        form.dataset.canDelete = String(report.contentDeletionSupported === true);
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
            if (form.dataset.canDelete !== 'true' && form.dataset.targetType !== 'TEMPLATE') action.querySelector('[value="CONTENT_DELETE"]').remove();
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
            if (temporary) {
                const nextKoreanMinute = new Date(Date.now() + (9 * 60 + 1) * 60_000);
                suspendedUntil.min = nextKoreanMinute.toISOString().slice(0, 16);
            } else suspendedUntil.value = '';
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
        const until = action.value === 'TEMPORARY_SUSPEND' ? suspendedUntil.value : null;
        return {...payload, action: action.value, suspendedUntil: until?.length === 16 ? until + ':00' : until};
    }

    async function processReport(form) {
        const reportId = form.dataset.reportId;
        const targetType = form.dataset.targetType;
        const submitButton = form.querySelector('button[type="submit"]');
        const payload = reportDecision(form);

        if (submitButton.disabled) return;
        if (payload.action === 'CONTENT_DELETE' && targetType !== 'TEMPLATE') {
            if (form.dataset.canDelete !== 'true') return;
            if (!window.confirm('신고된 원문을 삭제하고 신고를 완료할까요? 이 작업은 되돌릴 수 없습니다.')) return;
        }
        return reports.update({
            id: reportId, payload, button: submitButton,
            failure: '신고 처리에 실패했습니다.',
            reload: () => loadReviewingReports('reviewing')
        });
    }

    return {processReport, reportDecision, configureDecision};
}

if (typeof window !== 'undefined') mountReports(window, ReportFormat);
