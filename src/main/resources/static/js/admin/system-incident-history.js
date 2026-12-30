'use strict';

function bindIncidentLocations() {
    const byIp = new Map();
    for (const button of document.querySelectorAll('.admin-incident-ip button[data-request-group]')) {
        const ip = button.dataset.requestGroup.trim();
        if (!byIp.has(ip)) byIp.set(ip, []);
        const buttons = byIp.get(ip);
        buttons.push(button);
        button.addEventListener('click', () => loadIncidentLocation(buttons));
    }
}

async function loadIncidentLocation(buttons) {
    if (buttons[0].disabled) return;
    for (const button of buttons) {
        button.disabled = true;
        button.textContent = '지역 확인 중…';
    }
    let retry = '지역 확인 불가 · 다시 조회';
    try {
        const id = encodeURIComponent(buttons[0].dataset.incidentId);
        const response = await StudyClient.request(`/api/admin/system/incidents/${id}/location`, {
            credentials: 'include', retryBurst: true
        });
        if (response.status === 429) retry = '요청 제한 · 잠시 후 다시 조회';
        if (response.ok) {
            const location = await response.json();
            if (location.displayName && location.displayName !== '지역 확인 불가') {
                for (const button of buttons) button.replaceWith(`· ${location.displayName}`);
                return;
            }
        }
    } catch {
        // A failed lookup must not interrupt reading or acknowledging incidents.
    }
    for (const button of buttons) {
        button.textContent = retry;
        button.disabled = false;
    }
}

async function acknowledgeIncident(button) {
    if (button.disabled) return;
    const target = button.dataset.acknowledge;
    const all = target === 'all';
    if (all && !window.confirm(`모든 상태 코드의 미확인 장애 ${button.dataset.pendingCount}건을 확인 처리할까요?`)) return;

    button.disabled = true;
    try {
        const path = all ? 'acknowledge-all' : `${encodeURIComponent(target)}/acknowledge`;
        const response = await StudyClient.request(`/api/admin/system/incidents/${path}`, {method: 'PATCH', credentials: 'include'});
        const data = await response.json();
        if (!response.ok || data.result < 0) throw new Error(data.message || '장애 기록을 확인 처리하지 못했습니다.');
        window.location.reload();
    } catch (error) {
        button.disabled = false;
        window.alert(error.message || '장애 기록을 확인 처리하지 못했습니다.');
    }
}

for (const button of document.querySelectorAll('button[data-acknowledge]')) {
    button.addEventListener('click', () => acknowledgeIncident(button));
}
bindIncidentLocations();
