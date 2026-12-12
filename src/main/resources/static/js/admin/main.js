window.addEventListener('DOMContentLoaded', async () => {
    await loadActivityCards();
    await loadRecentReports();
});

async function loadActivityCards() {
    await loadActivityCard('/member/online', 'user-status', {
        label: 'LIVE',
        title: '현재 접속자',
        unit: '명',
        emptyMessage: '현재 접속 중인 사용자가 없습니다.',
    }, memberActivity);
    await loadActivityCard('/member/new', 'new-user', {
        label: 'LAST 24 HOURS',
        title: '신규 가입자',
        unit: '명',
        emptyMessage: '최근 가입한 사용자가 없습니다.',
    }, memberActivity);
    await loadActivityCard('/board/new', 'new-board', {
        label: 'LAST 7 DAYS',
        title: '신규 게시글',
        unit: '건',
        emptyMessage: '최근 등록된 게시글이 없습니다.',
    }, boardActivity);
    await loadActivityCard('/chat/active', 'active-chat-room', {
        label: 'LAST 1 HOUR',
        title: '활성 채팅방',
        unit: '개',
        emptyMessage: '최근 활성화된 채팅방이 없습니다.',
    }, chatActivity);
}

async function loadActivityCard(path, elementId, config, toItem) {
    const response = await fetchAdminRead('/api/admin' + path);
    const data = await response.json();
    if (data.count >= 0) {
        renderActivityCard(document.getElementById(elementId), {
            ...config, count: data.count, items: data.list.map(toItem),
        });
    }
}

async function loadRecentReports() {
    const reportDiv = document.getElementById('recent-report-list');
    reportDiv.innerHTML = '<div class="admin-report-empty">신고 목록을 불러오는 중입니다.</div>';

    try {
        const res = await fetchAdminRead('/api/admin/report');
        const data = await res.json();

        if (!res.ok || data.result < 0) {
            reportDiv.innerHTML = '<div class="admin-report-empty">신고 목록을 불러오지 못했습니다.</div>';
            return;
        }

        fnRecentReportDraw(data.list);
    } catch (error) {
        console.error(error);
        reportDiv.innerHTML = '<div class="admin-report-empty">신고 목록을 불러오지 못했습니다.</div>';
    }
}

function fnRecentReportDraw(reports) {
    const reportDiv = document.getElementById('recent-report-list');
    reportDiv.innerHTML = '';

    if (reports.length === 0) {
        reportDiv.innerHTML = '<div class="admin-report-empty">접수 대기 중인 신고가 없습니다.</div>';
        return;
    }

    reports.forEach(report => {
        const card = document.createElement('article');
        card.className = 'admin-report-card';
        card.onclick = function() {
            window.location.href = '/admin/report';
        };
        card.innerHTML = `
            <div class="admin-report-card-title">
                <strong>#${report.id} ${formatReportTargetType(report.targetType)}</strong>
                <span>${escapeHtml(formatReportReason(report))}</span>
            </div>
            <div class="admin-report-card-meta">대상 ID: ${escapeHtml(report.targetId)}</div>
            <div class="admin-report-card-meta">신고자: ${escapeHtml(report.reporterName)}</div>
            <p>${escapeHtml(report.description)}</p>
        `;
        reportDiv.append(card);
    });
}

function memberActivity(member) {
    return {
        badge: getInitial(member.name),
        imageUrl: member.profile,
        imageAlt: `${member.name} 프로필`,
        title: member.name,
        description: member.email,
    };
}

function boardActivity(board) {
    return {
        badge: '#',
        imageUrl: board.imageUrl,
        imageAlt: `게시글 #${board.id} 대표 이미지`,
        title: `게시글 #${board.id}`,
        description: `작성자 · ${board.memberName}`,
        onClick: () => fnBoardMove(board.id),
    };
}

function chatActivity(room) {
    return {
        badge: 'C',
        title: `채팅방 #${room.id}`,
        description: room.lastMessage ? `최근 메시지 · ${room.lastMessage}` : '아직 메시지가 없습니다.',
        onClick: () => fnChatRoomMove(room.roomId),
    };
}

function renderActivityCard(container, config) {
    const header = document.createElement('header');
    const heading = document.createElement('div');
    const label = document.createElement('span');
    const title = document.createElement('h3');
    const count = document.createElement('strong');
    const unit = document.createElement('span');
    const list = document.createElement('ul');

    header.className = 'admin-activity-card-header';
    heading.className = 'admin-activity-card-heading';
    label.className = 'admin-activity-label';
    count.className = 'admin-activity-count';
    unit.className = 'admin-activity-unit';
    list.className = 'admin-activity-list';

    label.innerText = config.label;
    title.innerText = config.title;
    count.innerText = config.count;
    unit.innerText = config.unit;

    heading.append(label, title);
    count.append(unit);
    header.append(heading, count);

    if (config.items.length === 0) {
        const empty = document.createElement('li');
        empty.className = 'admin-activity-empty';
        empty.innerText = config.emptyMessage;
        list.append(empty);
    } else {
        config.items.forEach(item => list.append(createActivityItem(item)));
    }

    container.replaceChildren(header, list);
}

function createActivityItem(item) {
    const row = document.createElement('li');
    const badge = document.createElement('span');
    const text = document.createElement('span');
    const title = document.createElement('strong');
    const description = document.createElement('span');

    row.className = 'admin-activity-item';
    badge.className = 'admin-activity-item-badge';
    text.className = 'admin-activity-item-text';
    description.className = 'admin-activity-item-description';

    badge.innerText = item.badge;

    if (item.imageUrl) {
        const image = document.createElement('img');
        image.className = 'admin-activity-item-image';
        image.alt = item.imageAlt || '';
        image.addEventListener('load', () => badge.classList.add('has-image'));
        image.addEventListener('error', () => {
            badge.classList.remove('has-image');
            image.remove();
        });
        image.src = item.imageUrl;
        badge.append(image);
    }

    title.innerText = item.title;
    description.innerText = item.description;
    text.append(title, description);
    row.append(badge, text);

    if (item.onClick) {
        const arrow = document.createElement('span');
        arrow.className = 'admin-activity-item-arrow';
        arrow.innerText = '›';
        row.classList.add('is-clickable');
        row.tabIndex = 0;
        row.setAttribute('role', 'link');
        row.append(arrow);
        row.addEventListener('click', item.onClick);
        row.addEventListener('keydown', event => {
            if (event.key === 'Enter' || event.key === ' ') {
                event.preventDefault();
                item.onClick();
            }
        });
    }

    return row;
}

function getInitial(name) {
    const normalizedName = String(name || '').trim();
    return normalizedName ? normalizedName.charAt(0).toUpperCase() : '?';
}

function formatBytes(bytes) {
    const units = ['B', 'KB', 'MB', 'GB', 'TB'];
    let value = Number(bytes || 0);
    let unitIndex = 0;

    while (value >= 1024 && unitIndex < units.length - 1) {
        value /= 1024;
        unitIndex += 1;
    }

    return value.toFixed(value >= 10 || unitIndex === 0 ? 0 : 1) + units[unitIndex];
}

function formatReportTargetType(value) {
    return {
        MEMBER: '회원',
        BOARD: '게시글',
        COMMENT: '댓글',
        CHAT_MESSAGE: '채팅 메시지'
    }[value] || value;
}

function formatReportReason(report) {
    const value = report.reason;
    const label = {
        SPAM: '스팸/도배',
        ABUSE: '욕설/괴롭힘',
        HATE: '혐오 표현',
        SEXUAL: '성적인 콘텐츠',
        FRAUD: '사기/허위 정보',
        PERSONAL_INFO: '개인정보 노출',
        COPYRIGHT: '저작권 침해',
        ETC: '기타'
    }[value] || value;

    const detail = report.reasonDetail;
    if (value === 'ETC' && detail) {
        return `${label}: ${detail}`;
    }

    return label;
}

function escapeHtml(value) {
    return String(value ?? '')
        .replaceAll('&', '&amp;')
        .replaceAll('<', '&lt;')
        .replaceAll('>', '&gt;')
        .replaceAll('"', '&quot;')
        .replaceAll("'", '&#39;');
}

function fnBoardMove(id) {
    window.location.href = `/board/view?id=` + id;
}

function fnChatRoomMove(id) {
    window.location.href = `/chat/chatRoom?roomId=` + id;
}
