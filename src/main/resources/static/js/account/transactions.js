(function () {
    const pageSize = 20;
    const {formatAmount, formatAccountNumber, escapeHtml} = window.AccountFormat;
    const dateFormatter = new Intl.DateTimeFormat('ko-KR', {
        year: 'numeric',
        month: '2-digit',
        day: '2-digit',
        hour: '2-digit',
        minute: '2-digit',
    });
    const page = document.querySelector('.account-transaction-page');
    const title = document.getElementById('transactionPageTitle');
    const description = document.getElementById('transactionPageDescription');
    const body = document.getElementById('transactionPageBody');

    const account = String(page.dataset.account || '').replace(/\D/g, '');
    let currentPage = 0;
    let isLoading = false;

    body.addEventListener('click', async (event) => {
        if (isLoading) {
            return;
        }

        const pageButton = event.target.closest('[data-page-action]');
        if (pageButton && pageButton.dataset.pageAction === 'previous') {
            await loadTransactions(Math.max(currentPage - 1, 0));
            return;
        }

        if (pageButton && pageButton.dataset.pageAction === 'next') {
            await loadTransactions(currentPage + 1);
            return;
        }

        const cancelButton = event.target.closest('[data-transaction-action="cancel"]');
        if (cancelButton) {
            await cancelTransaction(cancelButton.dataset.transactionId);
        }
    });

    window.addEventListener('load', () => loadTransactions(0));

    async function loadTransactions(pageNumber) {
        if (!account) {
            body.innerHTML = '<div class="account-page-message">조회할 계좌 정보가 없습니다</div>';
            return;
        }

        isLoading = true;
        title.innerText = '거래 내역';
        description.innerText = `${formatAccountNumber(account)} 계좌의 거래 내역`;
        body.innerHTML = '<div class="account-page-message">거래 내역을 불러오는 중입니다</div>';

        try {
            const response = await fetch(
                `/api/account/transactions?account=${encodeURIComponent(account)}&page=${encodeURIComponent(pageNumber)}`,
                {
                    credentials: 'include',
                }
            );
            const json = await response.json();

            if (json.result < 0) {
                alert(json.message || '다시 시도해주세요');
                body.innerHTML = '<div class="account-page-message">거래 내역을 불러오지 못했습니다</div>';
                return;
            }

            currentPage = json.page;
            renderTransactions(json);
        } catch (error) {
            console.error(error);
            alert('거래 내역 조회 중 오류가 발생했습니다');
            body.innerHTML = '<div class="account-page-message">거래 내역을 불러오지 못했습니다</div>';
        } finally {
            isLoading = false;
        }
    }

    function renderTransactions(data) {
        const transactions = data.list;

        if (transactions.length === 0) {
            body.innerHTML = '<div class="account-page-message">거래 내역이 없습니다</div>';
            return;
        }

        const fragment = document.createDocumentFragment();
        const list = document.createElement('ul');
        list.className = 'account-page-list account-transaction-list';

        transactions.forEach((transaction) => {
            const item = document.createElement('li');
            item.className = 'account-page-item account-transaction-item';
            item.innerHTML = renderTransaction(transaction);
            list.append(item);
        });

        fragment.append(list);
        fragment.append(renderPagination(data));

        body.innerHTML = '';
        body.append(fragment);
    }

    function renderPagination(data) {
        const wrapper = document.createElement('div');
        wrapper.className = 'account-transaction-pagination';

        const pageText = document.createElement('span');
        pageText.className = 'account-page-number';
        pageText.innerText = `${data.page + 1} / ${Math.max(data.totalPages, 1)} 페이지`;

        const previousButton = document.createElement('button');
        previousButton.type = 'button';
        previousButton.className = 'btn btn-outline-secondary';
        previousButton.dataset.pageAction = 'previous';
        previousButton.disabled = !data.hasPrevious;
        previousButton.innerText = '이전';

        const nextButton = document.createElement('button');
        nextButton.type = 'button';
        nextButton.className = 'btn btn-outline-primary';
        nextButton.dataset.pageAction = 'next';
        nextButton.disabled = !data.hasNext;
        nextButton.innerText = '다음';

        wrapper.append(previousButton, pageText, nextButton);
        return wrapper;
    }

    function paymentInfo(purpose, incoming) {
        if (purpose === 'TEMPLATE_REFUND') return {
            label: incoming ? '템플릿 환불 입금' : '템플릿 환불 지급',
            link: '<a href="/studio#store">템플릿 거래 내역</a>'
        };
        if (purpose === 'TEMPLATE') return {
            label: incoming ? '템플릿 판매 정산' : '템플릿 구매',
            link: '<a href="/studio#store">템플릿 거래 내역</a>'
        };
        if (purpose === 'SUPPORT') return {
            label: incoming ? '후원 받음' : '후원 보냄',
            link: incoming ? '<a href="/account/payments?tab=received">받은 후원</a>' : '<a href="/account/payments?tab=sent">보낸 후원</a>'
        };
        if (purpose === 'SPLIT') return {
            label: incoming ? '더치페이 받음' : '더치페이 납부',
            link: '<a href="/account/payments?tab=splits">정산 내역</a>'
        };
        return {label: incoming ? '게시글 판매 정산' : '게시글 구매',
            link: incoming ? '입출금 계좌 정산' : '<a href="/board/purchases">구매한 글</a>'};
    }

    function renderTransaction(transaction) {
        const payment = transaction.transactionType === 'PAYMENT';
        const statusLabel = getStatusLabel(transaction.transactionStatus);
        const isDeposit = transaction.depositAccount === account;
        const info = payment && paymentInfo(transaction.paymentPurpose, isDeposit);
        const typeLabel = payment ? info.label : getTypeLabel(transaction.transactionType);
        const cancelButton = transaction.cancelable
            ? `<button type="button" class="btn btn-outline-danger btn-sm" data-transaction-action="cancel" data-transaction-id="${escapeHtml(transaction.id)}">취소</button>`
            : '';

        return `
            <div class="account-transaction-row">
                <div>
                    <div class="account-page-name">${escapeHtml(typeLabel)}</div>
                    <div class="account-page-number">${escapeHtml(formatTransactionTime(transaction.transactionTime))}</div>
                </div>
                <div class="account-transaction-accounts">
                    ${payment ? info.link : `
                        <div>출금: ${escapeHtml(formatOptionalAccount(transaction.withdrawalAccount))}</div>
                        <div>입금: ${escapeHtml(formatOptionalAccount(transaction.depositAccount))}</div>`}
                </div>
                <div class="account-transaction-summary ${isDeposit ? 'deposit' : 'withdrawal'}">
                    <div class="account-page-amount">${isDeposit ? '+' : '-'}${formatAmount(transaction.amount)}원</div>
                    <div class="account-page-number">${escapeHtml(statusLabel)}</div>
                    ${cancelButton}
                </div>
            </div>
            ${transaction.memo ? `<div class="account-transaction-memo">${escapeHtml(transaction.memo)}</div>` : ''}`;
    }

    async function cancelTransaction(transactionId) {
        if (!confirm('거래를 취소하시겠습니까?')) {
            return;
        }

        isLoading = true;

        try {
            const response = await fetch(`/api/account/transactions/${encodeURIComponent(transactionId)}/cancel`, {
                method: 'PATCH',
                headers: {
                    'Content-Type': 'application/json; charset=utf-8',
                },
                credentials: 'include',
            });
            const json = await response.json();

            if (json.result < 0) {
                alert(json.message || '거래를 취소할 수 없습니다');
                return;
            }

            alert(json.message || '거래가 취소되었습니다');
            await loadTransactions(currentPage);
        } catch (error) {
            console.error(error);
            alert('거래 취소 중 오류가 발생했습니다');
        } finally {
            isLoading = false;
        }
    }

    function getTypeLabel(type) {
        const labels = {
            TRANSFER: '이체',
            DEPOSIT: '입금',
            WITHDRAWAL: '출금',
            PAYMENT: '결제',
            REFUND: '환불',
            FEE: '수수료',
            CANCEL: '취소',
            INTEREST: '이자',
            TERMINATION: '해지 정산',
            SAVINGS_PAYMENT: '적금 자동이체',
            TIME_DEPOSIT_OPENING: '예금 개설 입금',
        };

        return labels[type] || type || '-';
    }

    function getStatusLabel(status) {
        const labels = {
            COMPLETED: '완료',
            PENDING: '대기',
            FAILED: '실패',
            CANCELED: '취소',
        };

        return labels[status] || status || '-';
    }

    function formatTransactionTime(value) {
        if (!value) {
            return '-';
        }

        return dateFormatter.format(new Date(value));
    }

    function formatOptionalAccount(value) {
        return value ? formatAccountNumber(value) : '-';
    }

})();
