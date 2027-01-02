import {bindCounter, bindSubmit} from '../core/forms.mjs';

export function mountBugReport(window) {
    const {document, StudyClient, location} = window;
    const form = document.getElementById('bugReportForm');
    const fields = form.querySelector('fieldset');
    const submit = form.querySelector('button[type="submit"]');
    const count = document.getElementById('bugCount');
    const error = document.getElementById('bugError');
    const success = document.getElementById('bugSuccess');
    const {title, screen, description} = form.elements;

    const historyPanel = document.getElementById('history');
    const historyList = document.getElementById('bugHistory');
    const historyRequest = StudyClient.latestRead();
    async function refreshHistory() {
        if (!historyPanel?.open) return historyRequest.cancel();
        const signal = historyRequest.start();
        historyList.textContent = '불러오는 중…';
        try {
            const {reports} = await StudyClient.getJson('/api/organizer', {cache:'no-store', signal});
            if (signal.aborted) return;
            historyList.replaceChildren(...reports.map(report => {
                const entry = document.createElement('article');
                const details = document.createElement('small');
                entry.textContent = report.title;
                details.textContent = [report.state, window.StudyUI.stamp(report.updated),
                    report.build && '수정 버전 ' + report.build].filter(Boolean).join(' · ');
                entry.append(details);
                return entry;
            }));
            if (!reports.length) historyList.textContent = '접수한 버그 신고가 없어요.';
        } catch {
            if (!signal.aborted) historyList.textContent = '내역을 불러오지 못했어요. 닫았다 다시 열어 주세요.';
        } finally {
            historyRequest.finish(signal);
        }
    }
    if (historyPanel) {
        historyPanel.addEventListener('toggle', refreshHistory);
        if (location.hash === '#history') {
            historyPanel.open = true;
            if (historyPanel.closest?.('.tools-side')?.hidden) document.querySelector('.tools-open').click();
        }
    }

    let traceId;
    try {
        const last=JSON.parse(window.sessionStorage.getItem('study.lastFailure'));
        if(last && Date.now()-last.at<86400000 && /^[0-9a-f-]{36}$/i.test(last.id)) {
            traceId=last.id;document.getElementById('traceChoice').hidden=false;
        }
    } catch { /* Storage can be disabled. */ }

    const updateCount = bindCounter(description, count, size => size.toLocaleString('ko-KR') + ' / 2,000');
    bindSubmit(form, {
        button: submit, lock: fields, busyLabel: '보내는 중…', read: readBugReport, send: submitBugReport
    });

    function readBugReport() {
        error.textContent = '';
        for (const field of [title, description]) {
            if (!field.value.trim()) {
                error.textContent = field === title ? '제목을 입력해 주세요.' : '상세 내용을 입력해 주세요.';
                field.focus();
                return;
            }
        }

        const report = {
            title: title.value.trim(),
            screen: screen.value.trim() || null,
            description: description.value.trim()
        };
        if(traceId && form.elements.attachTrace?.checked) report.traceId=traceId;
        return report;
    }

    async function submitBugReport(report) {
        try {
            const response = await StudyClient.request(form.action, {method: 'POST', jsonBody: report});
            if (response.status !== 204) {
                if (response.status === 401 || response.redirected) {
                    error.textContent = '로그인 후 다시 신고해 주세요.';
                } else if (response.status === 429) {
                    error.textContent = '요청이 많습니다. 잠시 후 다시 시도해 주세요.';
                } else {
                    const data = response.status === 400 ? await response.json() : null;
                    error.textContent = data?.message || '신고를 접수하지 못했습니다. 잠시 후 다시 시도해 주세요.';
                }
                return;
            }
            form.reset();
            updateCount();
            form.hidden = true;
            success.hidden = false;
            success.focus();
            refreshHistory();
        } catch {
            error.textContent = '신고 접수를 확인할 수 없습니다. 연결 상태를 확인해 주세요.';
        }
    }

    document.getElementById('newReport').addEventListener('click', () => {
        success.hidden = true;
        form.hidden = false;
        title.focus();
    });
}

if (typeof window !== 'undefined') mountBugReport(window);
