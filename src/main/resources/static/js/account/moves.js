// Store only an opaque fingerprint and request ID, never the account numbers or amount.
window.AccountMoves = (() => {
    async function keyFor(owner, path, fields) {
        if (!owner) throw new Error('회원 정보를 확인해 주세요.');
        const input = JSON.stringify([owner, path, ...fields]);
        const digest = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(input));
        const hash = Array.from(new Uint8Array(digest), b => b.toString(16).padStart(2, '0')).join('');
        return 'account.pending.' + hash;
    }

    function update(key, action) {
        return navigator.locks ? navigator.locks.request(key, action) : action();
    }

    async function reserve(owner, path, fields) {
        const key = await keyFor(owner, path, fields);
        const {operationKey, retry} = await update(key, () => {
            const stored = localStorage.getItem(key);
            if (stored) return {operationKey: stored, retry: true};
            const id = crypto.randomUUID();
            localStorage.setItem(key, id);
            return {operationKey: id, retry: false};
        });
        const confirm = () => update(key, () => {
            if (localStorage.getItem(key) === operationKey) localStorage.removeItem(key);
        });
        return {operationKey, retry, confirm};
    }

    async function send(owner, path, details) {
        const {account, tranAccount, amount} = details;
        const {operationKey, retry, confirm} = await reserve(owner, path, [account, tranAccount || '', amount]);
        const response = await fetch('/api/account/' + path, {
            method: 'PATCH', headers: {'Content-Type': 'application/json; charset=utf-8'},
            credentials: 'include', body: JSON.stringify({...details, operationKey})
        });
        const json = await response.json();
        if (response.ok && json.result > 0) {
            await confirm();
            if (retry) json.message = '이전 요청 번호로 처리 결과를 확인했습니다.\n' + (json.message || '');
        }
        return json;
    }

    return {send, reserve};
})();
