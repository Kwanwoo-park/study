(() => {
    const endpoint = '/api/board/purchase';
    const won = value => Number(value).toLocaleString('ko-KR') + '원';

    function accountLink(status, message) {
        const link = document.createElement('a');
        link.href = '/account';
        link.textContent = '계좌 관리';
        status.replaceChildren(message + ' ', link);
    }

    async function loadAccounts(select, status) {
        select.disabled = true;
        status.textContent = '입출금 계좌를 불러오고 있어요.';
        try {
            const response = await fetch(endpoint, {cache: 'no-store'});
            if (!response.ok) throw new Error();
            const data = await response.json();
            if (!data.accounts.length) {
                accountLink(status, '활성 입출금 계좌가 필요해요.');
                return;
            }
            select.replaceChildren(...data.accounts.map(({account, name, amount}) => {
                const option = document.createElement('option');
                option.value = account;
                option.textContent = '끝자리 ' + account.slice(-4) + ' · ' + won(amount) + ' · ' + name;
                return option;
            }));
            status.textContent = '';
            select.disabled = false;
            return data;
        } catch {
            status.textContent = '계좌를 불러오지 못했어요. 페이지를 새로고침해 주세요.';
        }
    }

    async function checkout(panel) {
        const select = document.getElementById('paymentAccount');
        const status = document.getElementById('paymentStatus');
        const button = document.getElementById('purchaseButton');
        const price = Number(panel.dataset.price);
        const data = await loadAccounts(select, status);
        if (!data) return;

        function showBalance() {
            const balance = data.accounts[select.selectedIndex].amount;
            button.disabled = balance < price;
            if (button.disabled) accountLink(status, '잔액이 ' + won(price - balance) + ' 부족해요.');
            else status.textContent = '결제 후 잔액 ' + won(balance - price);
        }
        select.addEventListener('change', showBalance);
        showBalance();
        button.addEventListener('click', async () => {
            if (button.disabled || !confirm(won(price) + '을 결제하고 게시글을 열까요?')) return;
            button.disabled = select.disabled = true;
            status.textContent = '결제 중입니다.';
            try {
                const response = await fetch(endpoint, {
                    method: 'POST',
                    headers: {'Content-Type': 'application/json', 'X-XSRF-TOKEN': data.token},
                    body: JSON.stringify({boardId: Number(panel.dataset.boardId), account: select.value, expectedPrice: price}),
                });
                const result = await response.json();
                if (response.ok && result.result === 10) {
                    status.textContent = result.alreadyPurchased ? '이미 구매한 글입니다.' : '결제가 완료되었습니다.';
                    window.location.reload();
                    return;
                }
                status.textContent = result.message || '결제할 수 없어요. 새로고침 후 다시 확인해 주세요.';
            } catch {
                status.textContent = '결제 결과를 확인하지 못했어요. 새로고침하면 구매 여부를 확인할 수 있어요.';
            }
            button.disabled = select.disabled = false;
        });
    }

    window.BoardPayment = {loadAccounts};
    const panel = document.getElementById('boardCheckout');
    if (panel) checkout(panel);
})();
