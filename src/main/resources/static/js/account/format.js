(function () {
    const amountFormatter = new Intl.NumberFormat('ko-KR');

    function formatAmount(value) {
        return amountFormatter.format(value);
    }

    function formatAccountNumber(value) {
        const accountNumber = String(value || '').replace(/\D/g, '');

        if (accountNumber.length <= 3) {
            return accountNumber;
        }

        if (accountNumber.length <= 8) {
            return `${accountNumber.slice(0, 3)}-${accountNumber.slice(3)}`;
        }

        return `${accountNumber.slice(0, 3)}-${accountNumber.slice(3, 8)}-${accountNumber.slice(8)}`;
    }

    window.AccountFormat = {formatAmount, formatAccountNumber, escapeHtml};
})();
