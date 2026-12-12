'use strict';

async function loadIncidentLocations() {
    const byIp = new Map();
    for (const row of document.querySelectorAll('.admin-incident-ip [data-request-ip]')) {
        const ip = row.dataset.requestIp.trim();
        if (!ip || ip === 'UNKNOWN') continue;

        if (!byIp.has(ip)) byIp.set(ip, []);
        byIp.get(ip).push(row);
        row.textContent = '· 지역 확인 중…';
    }

    const groups = [...byIp.values()];
    const batchSize = 4;
    for (let index = 0; index < groups.length; index += batchSize) {
        await Promise.all(groups.slice(index, index + batchSize).map(async rows => {
            let location = '지역 확인 불가';
            try {
                const id = encodeURIComponent(rows[0].dataset.incidentId);
                const response = await fetchAdminRead(`/api/admin/system/incidents/${id}/location`);
                if (response.ok) {
                    const data = await response.json();
                    location = data.displayName || location;
                }
            } catch {
                // The incident remains visible when its location cannot be loaded.
            }
            rows.forEach(row => row.textContent = `· ${location}`);
        }));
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
        const response = await fetch(`/api/admin/system/incidents/${path}`, {method: 'PATCH', credentials: 'include'});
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
loadIncidentLocations();
