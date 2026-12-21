const loadPendingReports = AdminReports.createList({
    id: 'report-list',
    subject: '신고 목록',
    empty: '접수 대기 중인 신고가 없습니다.',
    render(report) {
        const accept = document.createElement('button');
        accept.type = 'button';
        accept.className = 'btn btn-success btn-sm';
        accept.textContent = '접수';
        accept.addEventListener('click', () => acceptReport(report.id, accept));
        return AdminReports.card(report, accept);
    }
});

window.addEventListener('load', () => loadPendingReports('pending'));

async function acceptReport(reportId, button) {
    button.disabled = true;
    const failure = '신고 접수에 실패했습니다.';
    try {
        const accepted = await AdminReports.update(reportId, {
            status: 'REVIEWING',
            action: 'NONE',
            reportMemo: '신고 접수'
        }, failure);
        if (accepted) await loadPendingReports('pending');
    } catch (error) {
        console.error(error);
        alert(failure);
    } finally {
        button.disabled = false;
    }
}
