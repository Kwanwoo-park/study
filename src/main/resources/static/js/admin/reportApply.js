window.addEventListener('load', loadPendingReports);

async function loadPendingReports() {
    const list = document.getElementById('report-list');
    list.innerHTML = '<div class="admin-report-empty">신고 목록을 불러오는 중입니다.</div>';

    try {
        const response = await fetch('/api/admin/report/pending', {
            credentials: 'include',
        });
        const data = await response.json();

        if (!response.ok || data.result < 0) {
            list.innerHTML = '<div class="admin-report-empty">신고 목록을 불러오지 못했습니다.</div>';
            return;
        }

        renderReports(data.list);
    } catch (error) {
        console.error(error);
        list.innerHTML = '<div class="admin-report-empty">신고 목록을 불러오지 못했습니다.</div>';
    }
}

function renderReports(reports) {
    const list = document.getElementById('report-list');
    list.innerHTML = '';

    if (reports.length === 0) {
        list.innerHTML = '<div class="admin-report-empty">접수 대기 중인 신고가 없습니다.</div>';
        return;
    }

    reports.forEach((report) => {
        const item = document.createElement('article');
        item.className = 'admin-report-item';
        item.innerHTML = `
            <div class="admin-report-item-header">
                <div>
                    <strong>#${report.id} ${escapeHtml(ReportFormat.target(report.targetType))}</strong>
                    <span>${escapeHtml(ReportFormat.reason(report))}</span>
                </div>
                <button type="button" class="btn btn-success btn-sm" onclick="acceptReport(${report.id})">접수</button>
            </div>
            <dl class="admin-report-meta">
                <div>
                    <dt>대상 ID</dt>
                    <dd>${escapeHtml(report.targetId)}</dd>
                </div>
                <div>
                    <dt>신고자</dt>
                    <dd>${escapeHtml(report.reporterName)} (${escapeHtml(report.reporterEmail)})</dd>
                </div>
                <div>
                    <dt>신고일</dt>
                    <dd>${escapeHtml(localDateTime(report.registerTime))}</dd>
                </div>
            </dl>
            <p class="admin-report-description">${escapeHtml(report.description)}</p>
            ${report.snapshot ? `<pre class="admin-report-snapshot">${escapeHtml(report.snapshot)}</pre>` : ''}
        `;
        list.append(item);
    });
}

async function acceptReport(reportId) {
    try {
        const response = await fetch(`/api/admin/report/${encodeURIComponent(reportId)}`, {
            method: 'PATCH',
            headers: {
                'Content-Type': 'application/json; charset=utf-8',
            },
            credentials: 'include',
            body: JSON.stringify({
                status: 'REVIEWING',
                action: 'NONE',
                reportMemo: '신고 접수'
            })
        });
        const data = await response.json();

        if (!response.ok || data.result < 0) {
            alert(data.message || '신고 접수에 실패했습니다.');
            return;
        }

        await loadPendingReports();
    } catch (error) {
        console.error(error);
        alert('신고 접수에 실패했습니다.');
    }
}
