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
    window.fetch = async (input, options) => {
        const request = input instanceof Request ? input : null;
        const method = (options?.method || request?.method || 'GET').toUpperCase();
        if (/^(GET|HEAD|OPTIONS|TRACE)$/.test(method)) return send(input, options);
        const url = new URL(request?.url || input, document.baseURI);
        if (url.origin !== location.origin || !/^\/(api|admin)\//.test(url.pathname)) return send(input, options);
        const headers = new Headers(options?.headers ?? request?.headers);
        headers.set('X-Study-CSRF', await token());
        const response = await send(input, {...options, headers, redirect: options?.redirect ?? 'error'});
        if (response.status === 403) pending = null; // Never retry a mutation automatically.
        return response;
    };
})();
