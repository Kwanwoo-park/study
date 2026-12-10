(function () {
    const list = document.getElementById('adminAppealList');
    const pagination = document.getElementById('adminAppealPagination');
    const params = new URLSearchParams(window.location.search);
    const selectedId = params.get('appealId');
    const filters = document.getElementById('adminAppealFilters');
    const statusNames = {PENDING: '검토 대기', REVIEWING: '검토 중', ACCEPTED: '승인', REJECTED: '반려'};
    let currentStatus = params.get('view') === 'history' ? 'ALL' : 'PENDING';
    let currentPage = 0;
    let latestLoad = 0;
    function markFilter() {
        filters.querySelectorAll('[data-status]').forEach(button => {
            button.setAttribute('aria-pressed', String(button.dataset.status === currentStatus));
        });
    }
    markFilter();
    filters.addEventListener('click', event => {
        const statusButton = event.target.closest('[data-status]');
        if (!statusButton || statusButton.dataset.status === currentStatus) return;
        currentStatus = statusButton.dataset.status;
        markFilter();
        loadAppeals(0);
    });
    list.addEventListener('click', handleAppealAction);
    loadAppeals(0);

    async function loadAppeals(page) {
        const load = ++latestLoad;
        currentPage = page;
        pagination.replaceChildren();
        list.textContent = '상소문을 불러오는 중입니다.';
        try {
            const filter = currentStatus === 'ALL' ? 'history=true' : `status=${currentStatus}`;
            const response = await fetch(`/api/admin/appeal?${filter}&page=${page}&size=20`, {
                credentials: 'include'
            });
            const data = await response.json();
            if (load !== latestLoad) return;
            if (!response.ok || data.result < 0) {
                list.textContent = data.message || '상소문을 불러오지 못했습니다.';
                return;
            }
            if (page > 0 && page >= data.totalPages) {
                return loadAppeals(Math.max(0, data.totalPages - 1));
            }
            currentPage = data.page;
            renderAppeals(data.list);
            renderPagination(data);
        } catch (error) {
            if (load !== latestLoad) return;
            console.error(error);
            list.textContent = '상소문을 불러오지 못했습니다.';
        }
    }

    function renderAppeals(appeals) {
        if (appeals.length === 0) {
            list.textContent = currentStatus === 'ALL' ? '접수된 상소문이 없습니다.' : `${statusNames[currentStatus]} 상태의 상소문이 없습니다.`;
            return;
        }
        list.innerHTML = appeals.map(item => `
            <article id="appeal-${escapeHtml(item.id)}" class="admin-appeal-card ${String(item.id) === selectedId ? 'selected' : ''}">
                <div class="admin-appeal-card-header">
                    <div>
                        <strong>${escapeHtml(item.title)}</strong>
                        <span>회원: ${escapeHtml(item.memberName || '-')}</span>
                        <span class="admin-appeal-email">이메일: ${escapeHtml(item.memberEmail)}</span>
                    </div>
                    <span class="admin-appeal-status">${statusNames[item.status]}</span>
                </div>
                <pre>${escapeHtml(item.content)}</pre>
                <div class="admin-appeal-meta">
                    <span>${item.memberBlocked ? '계정 차단 중' : '현재 차단 없음'}</span>
                    <span>상소 번호 ${escapeHtml(item.id)}</span>
                    <span>관련 신고 ${escapeHtml(item.reportId || '-')}</span>
                    <span>${escapeHtml(formatDate(item.registerTime))}</span>
                </div>
                ${decisionButtons(item)}
            </article>`).join('');

        if (selectedId) document.getElementById(`appeal-${selectedId}`)?.scrollIntoView({ block: 'center' });
    }

    function decisionButtons(item) {
        if (item.status !== 'PENDING' && item.status !== 'REVIEWING') return '';
        return `<div class="admin-appeal-actions" data-appeal-id="${escapeHtml(item.id)}">
            ${item.memberBlocked ? '<button type="button" class="btn btn-primary btn-sm" data-action="unblock">승인 및 차단 해제</button>' : ''}
            <button type="button" class="btn btn-outline-danger btn-sm" data-action="reject">반려</button>
        </div>`;
    }

    async function handleAppealAction(event) {
        const target = event.target.closest('[data-action]');
        if (!target || target.disabled) return;

        const actions = target.closest('[data-appeal-id]');
        const action = target.dataset.action;
        const question = action === 'reject' ? '이 상소문을 반려할까요?' : '이 회원의 차단을 해제하고 상소를 승인할까요?';
        if (!window.confirm(question)) return;

        const buttons = actions.querySelectorAll('button');
        buttons.forEach(button => { button.disabled = true; });
        try {
            const response = await fetch(`/api/admin/appeal/${encodeURIComponent(actions.dataset.appealId)}/${action}`, {
                method: 'PATCH',
                credentials: 'include'
            });
            const data = await response.json();
            if (!response.ok || data.result < 0) {
                window.alert(data.message || '상소문을 처리하지 못했습니다.');
                if (response.status === 409) await loadAppeals(currentPage);
                return;
            }
            window.alert(data.message);
            await loadAppeals(currentPage);
        } catch (error) {
            window.alert('상소문을 처리하지 못했습니다.');
        } finally {
            buttons.forEach(button => { button.disabled = false; });
        }
    }

    function renderPagination(data) {
        const totalPages = Math.max(data.totalPages, 1);
        pagination.replaceChildren();
        const previous = button('이전', currentPage > 0, () => loadAppeals(currentPage - 1));
        const pageText = document.createElement('span');
        pageText.textContent = `${currentPage + 1} / ${totalPages}`;
        const next = button('다음', currentPage + 1 < data.totalPages, () => loadAppeals(currentPage + 1));
        pagination.append(previous, pageText, next);
    }

    function button(label, enabled, handler) {
        const element = document.createElement('button');
        element.type = 'button';
        element.className = 'btn btn-outline-secondary';
        element.textContent = label;
        element.disabled = !enabled;
        element.addEventListener('click', handler);
        return element;
    }

    function formatDate(value) {
        return value ? new Intl.DateTimeFormat('ko-KR', { dateStyle: 'medium', timeStyle: 'short' }).format(new Date(value)) : '-';
    }

    function escapeHtml(value) {
        return String(value ?? '')
            .replaceAll('&', '&amp;')
            .replaceAll('<', '&lt;')
            .replaceAll('>', '&gt;')
            .replaceAll('"', '&quot;')
            .replaceAll("'", '&#39;');
    }
})();
