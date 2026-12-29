(function () {
    const {formatAmount, formatAccountNumber, escapeHtml} = window.AccountFormat;
    const page = document.querySelector('.account-page');
    const title = document.getElementById('accountPageTitle');
    const description = document.getElementById('accountPageDescription');
    const body = document.getElementById('accountPageBody');
    const accountCreateControls = document.getElementById('accountCreateControls');
    const accountCreateBtn = document.getElementById('accountCreateBtn');
    const accountTypeSelect = document.getElementById('accountTypeSelect');
    const savingsCreateOptions = document.getElementById('savingsCreateOptions');
    const savingsSourceSelect = document.getElementById('savingsSourceAccountSelect');
    const monthlySavingsAmount = document.getElementById('monthlySavingsAmount');
    const monthlySavingsDay = document.getElementById('monthlySavingsDay');
    const autoClosureConsent = document.getElementById('savingsAutoTerminationAcknowledged');
    const savingsSourceLabel = document.getElementById('savingsSourceAccountLabel');
    const savingsSourceHint = document.getElementById('savingsAutoSourceInfo');
    const depositOptions = document.getElementById('timeDepositCreateOptions');
    const depositSourceLabel = document.getElementById('timeDepositSourceAccountLabel');
    const depositSourceSelect = document.getElementById('timeDepositSourceAccountSelect');
    const depositSourceHint = document.getElementById('timeDepositAutoSourceInfo');
    const depositSourceBalance = document.getElementById('timeDepositSourceBalance');
    const timeDepositAmount = document.getElementById('timeDepositAmount');
    const depositTermMonths = document.getElementById('timeDepositMaturityMonths');

    const transferTarget = {
        account: String(page.dataset.tranAccount || '').replace(/\D/g, ''),
        name: page.dataset.tranName || '회원',
    };
    const isTransferPage = Boolean(transferTarget.account);
    let isLoading = false;
    let loadedAccounts = [];

    accountCreateControls.classList.toggle('hidden', isTransferPage);
    accountCreateBtn.addEventListener('click', createAccount);
    accountTypeSelect.addEventListener('change', updateAccountOptions);
    depositSourceSelect.addEventListener('change', updateDepositBalance);
    timeDepositAmount.addEventListener('input', updateDepositBalance);
    setDefaultSavingsDay();
    depositTermMonths.innerHTML = Array.from({ length: 24 }, (_, index) => {
        const months = index + 1;
        return `<option value="${months}"${months === 12 ? ' selected' : ''}>${months}개월</option>`;
    }).join('');

    body.addEventListener('click', async (event) => {
        const actionTarget = event.target.closest('[data-action]');
        if (!actionTarget) return;

        const action = actionTarget.dataset.action;
        const account = actionTarget.dataset.account;

        if (action === 'rename' || action === 'delete') {
            await manageAccount(action, account);
            return;
        }

        if (action === 'transfer-toggle') {
            toggleForm(`transferForm${account}`);
            return;
        }

        if (action === 'deposit-toggle') {
            toggleForm(`depositForm${account}`);
            return;
        }

        if (action === 'transactions') {
            window.location.href = `/account/transactions?account=${encodeURIComponent(account)}`;
            return;
        }

        if (action === 'transfer-submit') {
            await submitMove('tran', account, actionTarget.dataset.tranAccount, actionTarget.dataset.receiptOnly === 'true');
            return;
        }

        if (action === 'deposit-submit') {
            await submitMove('deposit', account);
            return;
        }

        if (action === 'terminate-toggle') {
            const settlementAccount = actionTarget.dataset.settlementAccount;
            if (settlementAccount) {
                await terminateAccount(account, settlementAccount);
            } else {
                toggleForm(`terminationForm${account}`);
            }
            return;
        }

        if (action === 'terminate-submit') {
            const settlementSelect = document.getElementById(`settlementAccount${account}`);
            await terminateAccount(account, settlementSelect.value);
        }
    });

    window.addEventListener('load', loadAccounts);

    async function loadAccounts() {
        if (isLoading) {
            return;
        }

        isLoading = true;
        body.innerHTML = '<div class="account-page-message">계좌를 불러오는 중입니다</div>';

        try {
            const response = await fetch('/api/account/list', {
                credentials: 'include',
            });
            const json = await response.json();

            if (json.result < 0) {
                alert(json.message || '다시 시도해주세요');
                return;
            }

            renderAccounts(json);
        } catch (error) {
            console.error(error);
            alert('다시 시도해주세요');
        } finally {
            isLoading = false;
        }
    }

    function canDelete(account) {
        return account.amount === 0 &&
            (account.accountType === 'DEPOSIT_WITHDRAWAL' || account.accountStatus === 'TERMINATED');
    }

    async function manageAccount(action, account) {
        if (isTransferPage || isLoading) return;
        const current = loadedAccounts.find(item => String(item.account) === account);
        if (!current) return;

        const number = formatAccountNumber(account);
        let path, options;
        if (action === 'rename') {
            const name = window.prompt(`${number} 계좌의 새 이름을 입력해 주세요.`, current.name || '')?.trim();
            if (name == null || name === current.name) return;
            if (!name || name.length > 100) return alert('계좌 이름은 1~100자로 입력해 주세요.');
            path = '/api/account/change/name';
            options = {method: 'PATCH', headers: {'Content-Type': 'application/json'}, body: JSON.stringify({account, name})};
        } else {
            if (!canDelete(current) || !window.confirm(`${number} 계좌를 삭제할까요? 삭제한 계좌는 복구할 수 없습니다.`)) return;
            path = `/api/account/delete?account=${encodeURIComponent(account)}`;
            options = {method: 'DELETE'};
        }

        isLoading = true;
        try {
            const response = await fetch(path, {...options, credentials: 'include', redirect: 'error'});
            const data = await response.json();
            if (!response.ok || !(data.result > 0)) return alert(data.message || '계좌를 변경하지 못했습니다.');
        } catch {
            return alert('계좌 변경 결과를 확인하지 못했습니다. 목록을 새로고침해 주세요.');
        } finally {
            isLoading = false;
        }
        await loadAccounts();
    }

    async function createAccount() {
        if (isLoading) {
            return;
        }

        const accountType = accountTypeSelect.value;
        if (accountType === 'DEPOSIT_WITHDRAWAL' && !confirmNewChecking()) {
            return;
        }

        isLoading = true;
        accountCreateBtn.disabled = true;

        try {
            const payload = buildAccountRequest(accountType);
            if (!payload) return;

            const response = await fetch('/api/account/create', {
                method: 'POST',
                headers: {
                    'Content-Type': 'application/json; charset=utf-8',
                },
                body: JSON.stringify(payload),
                credentials: 'include',
            });
            const json = await response.json();

            if (json.result < 0) {
                alert(json.message || '계좌 생성에 실패했습니다');
                return;
            }

            isLoading = false;
            await loadAccounts();
        } catch (error) {
            console.error(error);
            alert('계좌 생성에 실패했습니다');
        } finally {
            isLoading = false;
            accountCreateBtn.disabled = false;
        }
    }

    function buildAccountRequest(accountType) {
        const requiresCheckingAccount = accountType === 'INSTALLMENT_SAVINGS' || accountType === 'TIME_DEPOSIT';
        if (!requiresCheckingAccount) return {accountType};

        const hasCheckingAccount = loadedAccounts.some(account =>
            account.accountType === 'DEPOSIT_WITHDRAWAL' && account.accountStatus === 'ACTIVE');
        if (!hasCheckingAccount) {
            alert('예적금 계좌를 만들려면 먼저 입출금 계좌를 생성해주세요');
            return null;
        }
        if (accountType === 'INSTALLMENT_SAVINGS') return buildSavingsRequest(accountType);
        return buildDepositRequest(accountType);
    }

    function buildSavingsRequest(accountType) {
        const amount = Number(monthlySavingsAmount.value);
        const paymentDay = Number(monthlySavingsDay.value);
        if (amount < 10000) {
            alert('적금 월 납입액은 1만원 이상으로 입력해주세요');
            return null;
        }
        if (paymentDay < 1 || paymentDay > 31) {
            alert('자동이체일은 1일부터 31일 사이로 입력해주세요');
            return null;
        }
        if (!autoClosureConsent.checked) {
            alert('3일 내 미납 시 자동 해지되는 정책을 확인하고 동의해주세요');
            return null;
        }

        return {
            accountType,
            savingsSourceAccount: savingsSourceSelect.value,
            monthlySavingsAmount: amount,
            monthlySavingsDay: paymentDay,
            autoTerminationAcknowledged: true,
        };
    }

    function buildDepositRequest(accountType) {
        const amount = Number(timeDepositAmount.value);
        const maturityMonths = Number(depositTermMonths.value);
        const sourceAccount = selectedCheckingAccount(depositSourceSelect);
        if (!sourceAccount) {
            alert('예금 원금을 출금할 입출금 계좌를 선택해주세요');
            return null;
        }
        if (amount < 10000) {
            alert('예금 금액은 1만원 이상으로 입력해주세요');
            return null;
        }
        if (amount > sourceAccount.amount) {
            alert('선택한 입출금 계좌의 잔액이 부족합니다');
            return null;
        }
        if (maturityMonths < 1 || maturityMonths > 24) {
            alert('예금 만기 기간은 최대 24개월까지 선택할 수 있습니다');
            return null;
        }

        return {
            accountType,
            timeDepositSourceAccount: sourceAccount.account,
            timeDepositAmount: amount,
            maturityMonths,
        };
    }

    function confirmNewChecking() {
        return window.confirm([
            '입출금 계좌를 생성할까요?',
            '생성 직후 잔액은 0원이며, 송금과 예·적금 자동이체 및 만기 정산 계좌로 사용할 수 있습니다.'
        ].join('\n\n'));
    }

    function renderAccounts(data) {
        loadedAccounts = data.list;
        updateAccountOptions();
        const accounts = loadedAccounts.filter((account) =>
            !isTransferPage || (
                account.accountStatus === 'ACTIVE'
                && account.outgoingTransferAllowed === true
            )
        );

        title.innerText = isTransferPage
            ? `${transferTarget.name}님에게 이체`
            : `${data.name}님의 계좌목록`;
        description.innerText = isTransferPage
            ? `받는 계좌: ${formatAccountNumber(transferTarget.account)}`
            : '계좌를 생성하고 잔액을 확인할 수 있습니다';

        if (accounts.length === 0) {
            body.innerHTML = '<div class="account-page-message">생성된 계좌가 없습니다</div>';
            return;
        }

        const list = document.createElement('ul');
        list.className = 'account-page-list';
        const checkingAccounts = accounts.filter((account) =>
            account.accountType === 'DEPOSIT_WITHDRAWAL'
            && account.accountStatus === 'ACTIVE'
        );

        accounts.forEach((account) => {
            const accountId = escapeHtml(account.account);
            const canTransfer = account.accountStatus === 'ACTIVE' && account.outgoingTransferAllowed === true;
            const item = document.createElement('li');
            item.className = 'account-page-item';
            item.innerHTML = isTransferPage
                ? renderTransferAccount(account, accountId)
                : renderOwnAccount(account, accountId, canTransfer, checkingAccounts);
            list.append(item);
        });

        body.innerHTML = '';
        body.append(list);
    }

    function renderTransferAccount(account, accountId) {
        const receiptOnly = account.amount < 10000;
        return `
            <div class="account-page-row">
                <div>
                    <div class="account-page-name">${escapeHtml(account.name || '계좌')}</div>
                    <div class="account-type-badge">${escapeHtml(getAccountTypeName(account))}</div>
                    <div class="account-page-number">${escapeHtml(formatAccountNumber(account.account))}</div>
                </div>
                <div class="account-page-amount">${formatAmount(account.amount)}원</div>
                <div class="account-action-group">
                    <button type="button" class="btn btn-outline-primary" data-action="deposit-toggle" data-account="${accountId}">입금</button>
                    <button type="button" class="btn btn-success" data-action="transfer-toggle" data-account="${accountId}">${receiptOnly ? '이체 결과 확인' : '선택'}</button>
                </div>
            </div>
            <div class="account-transfer-form hidden" id="depositForm${accountId}">
                <input type="number" class="form-control account-transfer-input" id="depositAmount${accountId}" min="10000" step="10000" placeholder="입금 금액">
                <button type="button" class="btn btn-primary" data-action="deposit-submit" data-account="${accountId}">입금</button>
            </div>
            <div class="account-transfer-form hidden" id="transferForm${accountId}">
                <input type="number" class="form-control account-transfer-input" id="transferAmount${accountId}" min="10000" step="10000" placeholder="이체 금액">
                <button type="button" class="btn btn-primary" data-action="transfer-submit" data-account="${accountId}" data-receipt-only="${receiptOnly}" data-tran-account="${escapeHtml(transferTarget.account)}">${receiptOnly ? '결과 확인' : '이체'}</button>
            </div>`;
    }

    function renderOwnAccount(account, accountId, canTransfer, checkingAccounts) {
        const receiptOnly = account.amount < 10000;
        const accountStatus = account.accountStatus;
        const isActive = accountStatus === 'ACTIVE';
        const canDeposit = isActive && account.depositAllowed === true;
        const isInterestAccount = account.accountType === 'INSTALLMENT_SAVINGS'
            || account.accountType === 'TIME_DEPOSIT';
        const canTerminate = isInterestAccount && accountStatus !== 'TERMINATED';

        return `
            <div class="account-page-row">
                <div>
                    <div class="account-page-name">${escapeHtml(account.name || '계좌')}</div>
                    <div class="account-type-badge">${escapeHtml(getAccountTypeName(account))}</div>
                    <div class="account-status-badge ${accountStatus.toLowerCase()}">${escapeHtml(getAccountStatusName(accountStatus))}</div>
                    <div class="account-page-number">${escapeHtml(formatAccountNumber(account.account))}</div>
                    ${renderInterestDetails(account)}
                </div>
                <div class="account-page-amount">${formatAmount(account.amount)}원</div>
                <div class="account-action-group">
                    <button type="button" class="btn btn-outline-secondary" data-action="transactions" data-account="${accountId}">거래 내역</button>
                    ${canDeposit ? `<button type="button" class="btn btn-outline-primary" data-action="deposit-toggle" data-account="${accountId}">입금</button>` : ''}
                    ${canTransfer ? `<button type="button" class="btn btn-success" data-action="transfer-toggle" data-account="${accountId}">${receiptOnly ? '이체 결과 확인' : '계좌이체'}</button>` : ''}
                    ${canTerminate ? renderTerminationButton(accountId, checkingAccounts, accountStatus) : ''}
                </div>
            </div>
            <details class="mt-2">
                <summary>계좌 관리</summary>
                <div class="account-action-group mt-2">
                    <button type="button" class="btn btn-outline-secondary" data-action="rename" data-account="${accountId}">이름 변경</button>
                    ${canDelete(account) ? `<button type="button" class="btn btn-outline-danger" data-action="delete" data-account="${accountId}">계좌 삭제</button>` : ''}
                </div>
            </details>
            ${canDeposit ? `<div class="account-transfer-form hidden" id="depositForm${accountId}">
                <input type="number" class="form-control account-transfer-input" id="depositAmount${accountId}" min="10000" step="10000" placeholder="입금 금액">
                <button type="button" class="btn btn-primary" data-action="deposit-submit" data-account="${accountId}">입금</button>
            </div>` : ''}
            ${canTransfer ? `<div class="account-transfer-form hidden" id="transferForm${accountId}">
                <input type="text" class="form-control account-transfer-input" id="transferAccount${accountId}" placeholder="받는 계좌번호">
                <input type="number" class="form-control account-transfer-input" id="transferAmount${accountId}" min="10000" step="10000" placeholder="이체 금액">
                <button type="button" class="btn btn-primary" data-action="transfer-submit" data-account="${accountId}" data-receipt-only="${receiptOnly}">${receiptOnly ? '결과 확인' : '이체'}</button>
            </div>` : ''}
            ${canTerminate && checkingAccounts.length > 1 ? renderTerminationForm(accountId, checkingAccounts, accountStatus) : ''}`;
    }

    function renderTerminationButton(accountId, checkingAccounts, accountStatus) {
        if (checkingAccounts.length === 0) {
            return '<button type="button" class="btn btn-outline-danger" disabled title="정산받을 입출금 계좌가 필요합니다">입출금 계좌 필요</button>';
        }

        const settlementAccount = checkingAccounts.length === 1
            ? ` data-settlement-account="${escapeHtml(checkingAccounts[0].account)}"`
            : '';
        const label = accountStatus === 'MATURED' ? '만기 해지' : '중도 해지';

        return `<button type="button" class="btn btn-outline-danger" data-action="terminate-toggle" data-account="${accountId}"${settlementAccount}>${label}</button>`;
    }

    function renderTerminationForm(accountId, checkingAccounts, accountStatus) {
        const options = checkingAccounts.map((checkingAccount) => `
            <option value="${escapeHtml(checkingAccount.account)}">
                ${escapeHtml(checkingAccount.name)} (${escapeHtml(formatAccountNumber(checkingAccount.account))})
            </option>`).join('');
        const label = accountStatus === 'MATURED' ? '만기 해지' : '중도 해지';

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

    function updateAccountOptions() {
        const isSavings = accountTypeSelect.value === 'INSTALLMENT_SAVINGS';
        const isTimeDeposit = accountTypeSelect.value === 'TIME_DEPOSIT';
        savingsCreateOptions.classList.toggle('hidden', !isSavings);
        depositOptions.classList.toggle('hidden', !isTimeDeposit);

        const checkingAccounts = loadedAccounts.filter((account) =>
            account.accountType === 'DEPOSIT_WITHDRAWAL'
            && account.accountStatus === 'ACTIVE'
        );
        if (isSavings) {
            setDefaultSavingsDay();
            configureSourceSelect(
                checkingAccounts,
                savingsSourceSelect,
                savingsSourceLabel,
                savingsSourceHint
            );
        }
        if (isTimeDeposit) {
            configureSourceSelect(
                checkingAccounts,
                depositSourceSelect,
                depositSourceLabel,
                depositSourceHint
            );
            updateDepositBalance();
        }
    }

    function setDefaultSavingsDay() {
        if (!monthlySavingsDay.value) {
            monthlySavingsDay.value = String(new Date().getDate());
        }
    }

    function configureSourceSelect(checkingAccounts, select, label, autoInfo) {
        select.innerHTML = checkingAccounts.length === 0
            ? '<option value="">활성 입출금 계좌가 없습니다</option>'
            : checkingAccounts.map((account) => `<option value="${escapeHtml(account.account)}">${escapeHtml(account.name)} (${escapeHtml(formatAccountNumber(account.account))})</option>`).join('');
        const isSingleAccount = checkingAccounts.length === 1;
        select.disabled = checkingAccounts.length <= 1;
        select.classList.toggle('hidden', isSingleAccount);
        label.classList.toggle('hidden', isSingleAccount);
        autoInfo.classList.toggle('hidden', !isSingleAccount);
        if (isSingleAccount) {
            const account = checkingAccounts[0];
            autoInfo.innerHTML = `입출금 계좌 자동 선택: ${escapeHtml(account.name)} (${escapeHtml(formatAccountNumber(account.account))})`;
        }
    }

    function selectedCheckingAccount(select) {
        const selectedAccount = select.value;
        return loadedAccounts.find((account) =>
            account.account === selectedAccount
            && account.accountType === 'DEPOSIT_WITHDRAWAL'
            && account.accountStatus === 'ACTIVE'
        );
    }

    function updateDepositBalance() {
        const sourceAccount = selectedCheckingAccount(depositSourceSelect);
        if (!sourceAccount) {
            depositSourceBalance.innerText = '출금 가능한 입출금 계좌가 없습니다';
            return;
        }
        const balance = sourceAccount.amount;
        const requestedAmount = Math.max(Number(timeDepositAmount.value), 0);
        const remainingBalance = Math.max(balance - requestedAmount, 0);
        depositSourceBalance.innerText = requestedAmount > 0
            ? `현재 잔액 ${formatAmount(balance)}원 · 개설 후 잔액 ${formatAmount(remainingBalance)}원`
            : `현재 잔액 ${formatAmount(balance)}원`;
    }

    function toggleForm(formId) {
        const targetForm = document.getElementById(formId);
        body.querySelectorAll('.account-transfer-form').forEach((form) => {
            if (form !== targetForm) {
                form.classList.add('hidden');
            }
        });

        targetForm.classList.toggle('hidden');
    }

    async function submitMove(path, account, targetAccount, receiptOnly = false) {
        if (isLoading) return;

        const transfer = path === 'tran';
        const label = transfer ? '이체' : '입금';
        const details = {account};
        if (transfer) {
            const target = targetAccount || document.getElementById(`transferAccount${account}`).value;
            details.tranAccount = target.replace(/\D/g, '');
            if (!details.tranAccount) {
                alert('받는 계좌번호를 입력해주세요');
                return;
            }
        }

        const amountField = transfer ? 'transferAmount' : 'depositAmount';
        details.amount = Number(document.getElementById(amountField + account).value);
        if (!Number.isSafeInteger(details.amount) || details.amount < 10000) {
            alert(`${label} 금액은 1만 원 이상의 정수로 입력해 주세요.`);
            return;
        }

        if (transfer) {
            const source = loadedAccounts.find(item => String(item.account) === account);
            receiptOnly = receiptOnly || details.amount > source?.amount;
            if (receiptOnly) details.receiptOnly = true;
        }
        const review = [`${transfer ? '보내는' : '입금'} 계좌  ${formatAccountNumber(account)}`];
        if (transfer) review.push('받는 계좌  ' + formatAccountNumber(details.tranAccount));
        review.push(`금액  ${formatAmount(details.amount)}원`, '');
        review.push(receiptOnly ? '이전에 요청한 이체 결과만 확인합니다. 새 이체는 실행하지 않습니다.'
            : `위 내용으로 ${label}할까요?`);
        if (!window.confirm(review.join('\n'))) return;
        isLoading = true;
        try {
            const json = await window.AccountMoves.send(page.dataset.owner, path, details);
            alert(json.message || (transfer ? '거래 결과 메시지가 없습니다' : '입금 결과 메시지가 없습니다'));
            if (json.result > 0) {
                isLoading = false;
                await loadAccounts();
            }
        } catch (error) {
            console.error(error);
            alert(`${label} 결과를 확인하지 못했어요. 거래 내역을 확인하고, 같은 기기에서 같은 내용으로 다시 시도해 주세요.`);
        } finally {
            isLoading = false;
        }
    }

    async function terminateAccount(account, settlementAccount) {
        if (isLoading || !settlementAccount) return;

        isLoading = true;
        try {
            const accountPath = `/api/account/${encodeURIComponent(account)}`;
            const params = new URLSearchParams({settlementAccount});
            const previewResponse = await fetch(`${accountPath}/termination-preview?${params}`, {
                credentials: 'include', cache: 'no-store'
            });
            const preview = await previewResponse.json();
            if (!previewResponse.ok || preview.result < 0) {
                alert(preview.message || '정산액을 확인하지 못했습니다.');
                return;
            }
            const estimate = preview.settlement;
            const message = [
                estimate.matured ? '만기 해지 정산 미리보기' : '중도 해지 정산 미리보기',
                `원금 ${formatAmount(estimate.principal)}원 + 이자 ${formatAmount(estimate.interest)}원`,
                `예상 입금액 ${formatAmount(estimate.settlementAmount)}원`,
                `받을 계좌 ${formatAccountNumber(estimate.settlementAccount)}`,
                '실제 정산액은 해지 시점에 다시 계산됩니다.',
                '해지할까요?'
            ].join('\n');
            if (!window.confirm(message)) return;

            const response = await fetch(`${accountPath}/terminate`, {
                method: 'POST',
                headers: {
                    'Content-Type': 'application/json; charset=utf-8',
                },
                body: JSON.stringify({ settlementAccount }),
                credentials: 'include',
            });
            const json = await response.json();
            if (!response.ok || json.result < 0) {
                alert(json.message || '계좌 해지에 실패했습니다');
                return;
            }

            const settlement = json.settlement;
            alert(`${json.message}\n원금 ${formatAmount(settlement.principal)}원 + 이자 ${formatAmount(settlement.interest)}원`);
            isLoading = false;
            await loadAccounts();
        } catch (error) {
            console.error(error);
            alert('계좌 해지 중 오류가 발생했습니다');
        } finally {
            isLoading = false;
        }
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

        return new Intl.DateTimeFormat('ko-KR', {
            year: 'numeric',
            month: '2-digit',
            day: '2-digit',
        }).format(date);
    }

})();
