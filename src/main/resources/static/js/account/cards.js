window.createAccountCards = function (transferTarget) {
    'use strict';
    const {formatAmount, formatAccountNumber, escapeHtml} = window.AccountFormat;
    const isTransferPage = Boolean(transferTarget.account);
    const dateFormatter = new Intl.DateTimeFormat('ko-KR', {year: 'numeric', month: '2-digit', day: '2-digit'});

    function isActiveChecking(account) {
        return account.accountType === 'DEPOSIT_WITHDRAWAL' && account.accountStatus === 'ACTIVE';
    }

    function allowsTransfer(account) {
        return account.accountStatus === 'ACTIVE' && account.outgoingTransferAllowed === true;
    }

    function canDelete(account) {
        return account.amount === 0 &&
            (account.accountType === 'DEPOSIT_WITHDRAWAL' || account.accountStatus === 'TERMINATED');
    }

    function renderAccount(account, checkingAccounts) {
        const accountId = escapeHtml(account.account);
        const receiptOnly = account.amount < 10000;
        const accountStatus = account.accountStatus;
        const isActive = accountStatus === 'ACTIVE';
        const canDeposit = isTransferPage || (isActive && account.depositAllowed === true);
        const canTransfer = allowsTransfer(account);
        const transferLabel = isTransferPage ? '선택' : '계좌이체';
        const isInterestAccount = account.accountType === 'INSTALLMENT_SAVINGS'
            || account.accountType === 'TIME_DEPOSIT';
        const terminationLabel = accountStatus === 'MATURED' ? '만기 해지' : '중도 해지';
        const canTerminate = !isTransferPage && isInterestAccount && accountStatus !== 'TERMINATED';

        return `
            <div class="account-page-row">
                <div>
                    <div class="account-page-name">${escapeHtml(account.name || '계좌')}</div>
                    <div class="account-type-badge">${escapeHtml(getAccountTypeName(account))}</div>
                    ${isTransferPage ? '' : `<div class="account-status-badge ${escapeHtml(accountStatus.toLowerCase())}">${escapeHtml(getAccountStatusName(accountStatus))}</div>`}
                    <div class="account-page-number">${escapeHtml(formatAccountNumber(account.account))}</div>
                    ${isTransferPage ? '' : renderInterestDetails(account)}
                </div>
                <div class="account-page-amount">${formatAmount(account.amount)}원</div>
                <div class="account-action-group">
                    ${isTransferPage ? '' : `<button type="button" class="btn btn-outline-secondary" data-action="transactions" data-account="${accountId}">거래 내역</button>`}
                    ${canDeposit ? `<button type="button" class="btn btn-outline-primary" data-action="deposit-toggle" data-account="${accountId}">입금</button>` : ''}
                    ${canTransfer ? `<button type="button" class="btn btn-success" data-action="transfer-toggle" data-account="${accountId}">${receiptOnly ? '이체 결과 확인' : transferLabel}</button>` : ''}
                    ${canTerminate ? renderTerminationButton(accountId, checkingAccounts, terminationLabel) : ''}
                </div>
            </div>
            ${isTransferPage ? '' : renderManagement(account, accountId)}
            ${canDeposit ? renderDepositForm(accountId) : ''}
            ${canTransfer ? renderTransferForm(accountId, receiptOnly) : ''}
            ${canTerminate && checkingAccounts.length > 1 ? renderTerminationForm(accountId, checkingAccounts, terminationLabel) : ''}`;
    }

    function renderManagement(account, accountId) {
        return `
            <details class="mt-2">
                <summary>계좌 관리</summary>
                <div class="account-action-group mt-2">
                    <button type="button" class="btn btn-outline-secondary" data-action="rename" data-account="${accountId}">이름 변경</button>
                    ${canDelete(account) ? `<button type="button" class="btn btn-outline-danger" data-action="delete" data-account="${accountId}">계좌 삭제</button>` : ''}
                </div>
            </details>`;
    }

    function renderDepositForm(accountId) {
        return `
            <div class="account-transfer-form hidden" id="depositForm${accountId}">
                <input type="number" class="form-control account-transfer-input" id="depositAmount${accountId}" min="10000" step="10000" placeholder="입금 금액">
                <button type="button" class="btn btn-primary" data-action="deposit-submit" data-account="${accountId}">입금</button>
            </div>`;
    }

    function renderTransferForm(accountId, receiptOnly) {
        const target = isTransferPage ? ` data-tran-account="${escapeHtml(transferTarget.account)}"` : '';
        return `
            <div class="account-transfer-form hidden" id="transferForm${accountId}">
                ${isTransferPage ? '' : `<input type="text" class="form-control account-transfer-input" id="transferAccount${accountId}" placeholder="받는 계좌번호">`}
                <input type="number" class="form-control account-transfer-input" id="transferAmount${accountId}" min="10000" step="10000" placeholder="이체 금액">
                <button type="button" class="btn btn-primary" data-action="transfer-submit" data-account="${accountId}" data-receipt-only="${receiptOnly}"${target}>${receiptOnly ? '결과 확인' : '이체'}</button>
            </div>`;
    }

    function renderTerminationButton(accountId, checkingAccounts, label) {
        if (checkingAccounts.length === 0) {
            return '<button type="button" class="btn btn-outline-danger" disabled title="정산받을 입출금 계좌가 필요합니다">입출금 계좌 필요</button>';
        }

        const settlementAccount = checkingAccounts.length === 1
            ? ` data-settlement-account="${escapeHtml(checkingAccounts[0].account)}"`
            : '';

        return `<button type="button" class="btn btn-outline-danger" data-action="terminate-toggle" data-account="${accountId}"${settlementAccount}>${label}</button>`;
    }

    function renderTerminationForm(accountId, checkingAccounts, label) {
        const options = checkingAccounts.map((checkingAccount) => `
            <option value="${escapeHtml(checkingAccount.account)}">
                ${escapeHtml(checkingAccount.name)} (${escapeHtml(formatAccountNumber(checkingAccount.account))})
            </option>`).join('');

        return `<div class="account-transfer-form hidden" id="terminationForm${accountId}">
            <select class="form-control" id="settlementAccount${accountId}" aria-label="정산받을 입출금 계좌">${options}</select>
            <button type="button" class="btn btn-danger" data-action="terminate-submit" data-account="${accountId}">${label}</button>
        </div>`;
    }

    function renderInterestDetails(account) {
        if (account.accountType === 'DEPOSIT_WITHDRAWAL') return '';

        const rate = account.annualInterestRatePercent;
        const maturity = account.maturityAt ? formatDate(account.maturityAt) : '-';
        const interestLabel = account.accountStatus === 'TERMINATED' ? '지급 이자' : '예상 이자';

        const savingsDetails = account.accountType === 'INSTALLMENT_SAVINGS'
            ? `<span>자동이체 ${formatAmount(account.monthlySavingsAmount)}원 / 매월 ${escapeHtml(account.monthlySavingsDay || '-')}일</span>
               <span>출금 계좌 ${escapeHtml(formatAccountNumber(account.savingsSourceAccount))}</span>
               <span>다음 납입일 ${escapeHtml(account.nextSavingsPaymentDate ? formatDate(account.nextSavingsPaymentDate) : '-')}</span>`
            : '';
        const timeDepositDetails = account.accountType === 'TIME_DEPOSIT'
            ? `<span>약정 기간 ${escapeHtml(account.maturityMonths || '-')}개월</span>`
            : '';

        return `<div class="account-interest-info">
            <span>연 ${escapeHtml(rate)}%</span>
            <span>만기 ${escapeHtml(maturity)}</span>
            <span>${interestLabel} ${formatAmount(account.estimatedInterest)}원</span>
            ${savingsDetails}
            ${timeDepositDetails}
        </div>`;
    }

    function getAccountTypeName(account) {
        const names = {
            DEPOSIT_WITHDRAWAL: '입출금',
            INSTALLMENT_SAVINGS: '적금',
            TIME_DEPOSIT: '예금',
        };

        return names[account.accountType] || '입출금';
    }

    function getAccountStatusName(status) {
        const names = {
            ACTIVE: '정상',
            MATURED: '만기',
            TERMINATED: '해지',
        };

        return names[status] || status;
    }

    function formatDate(value) {
        const date = new Date(value);
        if (Number.isNaN(date.getTime())) return '-';

        return dateFormatter.format(date);
    }

    return {isTransferPage, isActiveChecking, allowsTransfer, canDelete, renderAccount};
};
