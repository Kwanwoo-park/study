'use strict';

const refresh = document.getElementById('token-session-refresh');
refresh.addEventListener('click', loadTokenSessions);
loadTokenSessions();

async function loadTokenSessions() {
    if (refresh.disabled) return;
    refresh.disabled = true;
    const tokenList = document.getElementById('token-session-list');
    tokenList.setAttribute('aria-busy', 'true');
    try {
        const response = await fetchRead('/api/admin/token/sessions');
        const data = await response.json();
        if (!response.ok || data.result < 0) throw new Error('토큰 접속 정보 조회 실패');
        renderTokenSessions(data.list);
    } catch (error) {
        console.error(error);
        tokenList.innerHTML = '<div class="admin-token-empty error" role="status">로그인 접속 정보를 불러오지 못했습니다.</div>';
    } finally {
        tokenList.removeAttribute('aria-busy');
        refresh.disabled = false;
    }
}

function renderTokenSessions(sessions) {
    const tokenList = document.getElementById('token-session-list');
    tokenList.replaceChildren();

    if (sessions.length === 0) {
        const empty = document.createElement('div');
        empty.className = 'admin-token-empty';
        empty.setAttribute('role', 'status');
        empty.innerText = '현재 활성 로그인 세션이 없습니다.';
        tokenList.append(empty);
        return;
    }

    sessions.forEach(session => {
        const item = document.createElement('article');
        const identity = document.createElement('div');
        const client = document.createElement('span');
        const member = document.createElement('strong');
        const ip = document.createElement('span');
        const expiry = document.createElement('time');
        const location = session.ipLocation?.displayName || '지역 확인 불가';

        item.className = 'admin-token-item';
        identity.className = 'admin-token-identity';
        client.className = 'admin-token-client';
        switch (session.client) {
            case 'WEB': client.textContent = '웹 브라우저'; break;
            case 'ANDROID': case 'IOS': case 'MACOS': case 'MOBILE': client.textContent = '모바일 앱'; break;
            default: client.textContent = '접속 환경 미상';
        }
        member.innerText = session.memberEmail || `회원 ${session.memberId || '-'}`;
        ip.innerText = `로그인·갱신 시 기록된 IP ${session.ipAddress || 'UNKNOWN'} · ${location}`;
        if (session.expiresAt) expiry.dateTime = session.expiresAt;
        expiry.innerText = `만료 ${localDateTime(session.expiresAt)}`;
        identity.append(client, member);
        item.append(identity, ip, expiry);
        tokenList.append(item);
    });
}
