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
                const response = await fetch(`/api/admin/system/incidents/${id}/location`, {credentials: 'include'});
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

loadIncidentLocations();
