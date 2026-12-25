// Only attach the web token to same-origin writes. Other security chains keep their own tokens.
(() => {
    if (window.studyWriteProtection) return;
    window.studyWriteProtection = true;
    const send = window.fetch.bind(window);
    let pending;
    function token() {
        if (!pending) {
            pending = send('/api/member/csrf', {credentials: 'same-origin', cache: 'no-store'})
                .then(async response => {
                    if (!response.ok) throw new Error('보안 확인에 실패했습니다.');
                    const data = await response.json();
                    if (!data.token) throw new Error('보안 토큰을 확인할 수 없습니다.');
                    return data.token;
                }).catch(error => { pending = null; throw error; });
        }
        return pending;
    }
    function confirmPayment(message) {
        const dialog = document.createElement('dialog');
        if (!dialog.showModal) return window.prompt(message);
        return new Promise(resolve => {
            const form = document.createElement('form');
            const title = document.createElement('h2');
            const details = document.createElement('p');
            const code = document.createElement('input');
            const confirm = document.createElement('button');
            const cancel = document.createElement('button');
            dialog.setAttribute('aria-label', '거래 승인');
            dialog.className = 'rounded-3 border-0 shadow p-4';
            dialog.style.maxWidth = 'min(26rem, 92vw)';
            title.textContent = '거래 승인';
            title.className = 'h5';
            details.textContent = message;
            details.style.whiteSpace = 'pre-line';
            details.style.overflowWrap = 'anywhere';
            Object.assign(code, {inputMode: 'numeric', pattern: '[0-9]{6}', maxLength: 6,
                autocomplete: 'one-time-code', placeholder: '승인번호 6자리', required: true,
                className: 'form-control mb-3', autofocus: true});
            code.setAttribute('aria-label', '이메일 승인번호 6자리');
            Object.assign(confirm, {textContent: '승인', type: 'submit', className: 'btn btn-primary'});
            Object.assign(cancel, {textContent: '취소', type: 'button', className: 'btn btn-outline-secondary me-2'});
            cancel.onclick = () => dialog.close();
            form.onsubmit = event => {
                event.preventDefault();
                if (/^[0-9]{6}$/.test(code.value)) dialog.close('approved');
            };
            dialog.onclose = () => {
                const answer = dialog.returnValue === 'approved' ? code.value : null;
                code.value = '';
                dialog.remove();
                resolve(answer);
            };
            form.append(title, details, code, cancel, confirm);
            dialog.append(form);
            document.body.append(dialog);
            dialog.showModal();
        });
    }
    window.fetch = async (input, options) => {
        const request = input instanceof Request ? input : null;
        const method = (options?.method || request?.method || 'GET').toUpperCase();
        if (/^(GET|HEAD|OPTIONS|TRACE)$/.test(method)) return send(input, options);
        const url = new URL(request?.url || input, document.baseURI);
        if (url.origin !== location.origin || !/^\/(api|admin)\//.test(url.pathname)) return send(input, options);
        const headers = new Headers(options?.headers ?? request?.headers);
        headers.set('X-Study-CSRF', await token());
        const init = {...options, headers, redirect: options?.redirect ?? 'error'};
        let response = await send(input, init);
        if (response.status === 428 && !request && typeof init.body === 'string' && !headers.has('X-Study-Payment-Code')) {
            const challenge = await response.clone().json();
            if (challenge.code === 'PAYMENT_APPROVAL') {
                const answer = await confirmPayment(challenge.message);
                if (!/^[0-9]{6}$/.test(answer || '')) return new Response(
                    JSON.stringify({result: -1, message: '거래 승인을 취소했습니다.'}),
                    {status: 400, headers: {'Content-Type': 'application/json'}});
                const approved = new Headers(headers);
                approved.set('X-Study-Payment-Code', answer);
                response = await send(url.href, {...init, method, headers: approved, redirect: 'error'});
            }
        }
        if (response.status === 403) pending = null; // Never retry a mutation automatically.
        return response;
    };
})();
