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
    const {isTransferPage, isActiveChecking, allowsTransfer, canDelete, renderAccount} = window.createAccountCards(transferTarget);
    let isLoading = false;
    let loadedAccounts = [];

    accountCreateControls.classList.toggle('hidden', isTransferPage);
    accountCreateBtn.addEventListener('click', () => runExclusive(createAccount));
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
            await runExclusive(manageAccount, action, account);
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
            await runExclusive(submitMove, 'tran', account, actionTarget.dataset.tranAccount, actionTarget.dataset.receiptOnly === 'true');
            return;
        }

        if (action === 'deposit-submit') {
            await runExclusive(submitMove, 'deposit', account);
            return;
        }

        if (action === 'terminate-toggle') {
            const settlementAccount = actionTarget.dataset.settlementAccount;
            if (settlementAccount) {
                await runExclusive(terminateAccount, account, settlementAccount);
            } else {
                toggleForm(`terminationForm${account}`);
            }
            return;
        }

        if (action === 'terminate-submit') {
            const settlementSelect = document.getElementById(`settlementAccount${account}`);
            await runExclusive(terminateAccount, account, settlementSelect.value);
        }
    });

    window.addEventListener('load', () => runExclusive(loadAccounts));

    // A mutation and its follow-up refresh share one lock, including confirmation and error paths.
    async function runExclusive(operation, ...args) {
        if (isLoading) return;
        isLoading = true;
        try {
            await operation(...args);
        } finally {
            isLoading = false;
        }
    }

    // Account endpoints use different result codes. Each action decides when to refresh.
    async function accountRequest(path, options = {}) {
        const response = await StudyClient.request('/api/account/' + path, {...options, credentials: 'include'});
        return {ok: response.ok, data: await response.json()};
    }

    async function loadAccounts() {
        body.innerHTML = '<div class="account-page-message">계좌를 불러오는 중입니다</div>';

        try {
            const {data: json} = await accountRequest('list');

            if (json.result < 0) {
                alert(json.message || '다시 시도해주세요');
                return;
            }

            renderAccounts(json);
        } catch (error) {
            console.error(error);
            alert('다시 시도해주세요');
        }
    }

    async function manageAccount(action, account) {
        if (isTransferPage) return;
        const current = loadedAccounts.find(item => String(item.account) === account);
        if (!current) return;

        const number = formatAccountNumber(account);
        let path, options;
        if (action === 'rename') {
            const name = window.prompt(`${number} 계좌의 새 이름을 입력해 주세요.`, current.name || '')?.trim();
            if (name == null || name === current.name) return;
            if (!name || name.length > 100) return alert('계좌 이름은 1~100자로 입력해 주세요.');
            path = 'change/name';
            options = {method: 'PATCH', jsonBody: {account, name}};
        } else {
            if (!canDelete(current) || !window.confirm(`${number} 계좌를 삭제할까요? 삭제한 계좌는 복구할 수 없습니다.`)) return;
            path = `delete?account=${encodeURIComponent(account)}`;
            options = {method: 'DELETE'};
        }

        try {
            const {ok, data} = await accountRequest(path, {...options, redirect: 'error'});
            if (!ok || !(data.result > 0)) return alert(data.message || '계좌를 변경하지 못했습니다.');
        } catch {
            return alert('계좌 변경 결과를 확인하지 못했습니다. 목록을 새로고침해 주세요.');
        }
        await loadAccounts();
    }

    async function createAccount() {
        const accountType = accountTypeSelect.value;
        if (accountType === 'DEPOSIT_WITHDRAWAL' && !confirmNewChecking()) {
            return;
        }

        accountCreateBtn.disabled = true;

        try {
            const payload = buildAccountRequest(accountType);
            if (!payload) return;

            const {data: json} = await accountRequest('create', {method: 'POST', jsonBody: payload});

            if (json.result < 0) {
                alert(json.message || '계좌 생성에 실패했습니다');
                return;
            }

            await loadAccounts();
        } catch (error) {
            console.error(error);
            alert('계좌 생성에 실패했습니다');
        } finally {
            accountCreateBtn.disabled = false;
        }
    }

    function buildAccountRequest(accountType) {
        const requiresCheckingAccount = accountType === 'INSTALLMENT_SAVINGS' || accountType === 'TIME_DEPOSIT';
        if (!requiresCheckingAccount) return {accountType};

        const hasCheckingAccount = loadedAccounts.some(isActiveChecking);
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
        const accounts = isTransferPage ? loadedAccounts.filter(allowsTransfer) : loadedAccounts;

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
        const checkingAccounts = accounts.filter(isActiveChecking);

        accounts.forEach((account) => {
            const item = document.createElement('li');
            item.className = 'account-page-item';
            item.innerHTML = renderAccount(account, checkingAccounts);
            list.append(item);
        });

        body.replaceChildren(list);
    }

    function updateAccountOptions() {
        const isSavings = accountTypeSelect.value === 'INSTALLMENT_SAVINGS';
        const isTimeDeposit = accountTypeSelect.value === 'TIME_DEPOSIT';
        savingsCreateOptions.classList.toggle('hidden', !isSavings);
        depositOptions.classList.toggle('hidden', !isTimeDeposit);

        const checkingAccounts = loadedAccounts.filter(isActiveChecking);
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
            && isActiveChecking(account)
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
        try {
            const json = await window.AccountMoves.send(page.dataset.owner, path, details);
            alert(json.message || (transfer ? '거래 결과 메시지가 없습니다' : '입금 결과 메시지가 없습니다'));
            if (json.result > 0) {
                await loadAccounts();
            }
        } catch (error) {
            console.error(error);
            alert(`${label} 결과를 확인하지 못했어요. 거래 내역을 확인하고, 같은 기기에서 같은 내용으로 다시 시도해 주세요.`);
        }
    }

    async function terminateAccount(account, settlementAccount) {
        if (!settlementAccount) return;

        try {
            const accountPath = encodeURIComponent(account);
            const params = new URLSearchParams({settlementAccount});
            const {ok: previewOk, data: preview} = await accountRequest(`${accountPath}/termination-preview?${params}`, {
                cache: 'no-store'
            });
            if (!previewOk || preview.result < 0) {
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

            const {ok, data: json} = await accountRequest(`${accountPath}/terminate`, {
                method: 'POST', jsonBody: {settlementAccount},
            });
            if (!ok || json.result < 0) {
                alert(json.message || '계좌 해지에 실패했습니다');
                return;
            }

            const settlement = json.settlement;
            alert(`${json.message}\n원금 ${formatAmount(settlement.principal)}원 + 이자 ${formatAmount(settlement.interest)}원`);
            await loadAccounts();
        } catch (error) {
            console.error(error);
            alert('계좌 해지 중 오류가 발생했습니다');
        }
    }

})();
