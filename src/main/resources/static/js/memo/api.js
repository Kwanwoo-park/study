(function () {
    'use strict';

    const api = '/api/memos';
    let csrfPromise = null;

    async function request(path = '', options = {}, csrfRetried = false) {
        const headers = {Accept: 'application/json', ...options.headers};
        const mutation = options.method && options.method !== 'GET';
        if (mutation) {
            csrfPromise ||= request('/csrf').catch(error => { csrfPromise = null; throw error; });
            const csrf = await csrfPromise;
            headers[csrf.headerName] = csrf.token;
        }
        const response = await StudyClient.request(api + path, {
            credentials: 'same-origin', cache: 'no-store', ...options, headers
        });
        if (response.status === 204) return null;
        const body = await response.json().catch(() => null);
        if (response.status === 403 && mutation && body?.code === 'CSRF_INVALID' && !csrfRetried) {
            csrfPromise = null;
            // Reuse the exact URL, body and operationKey; typing during recovery stays in the editor.
            return request(path, options, true);
        }
        if (!response.ok || !body) {
            if (response.status === 403) csrfPromise = null;
            const error = new Error(requestErrorMessage(response.status, body));
            error.status = response.status;
            throw error;
        }
        return body;
    }

    function requestErrorMessage(code, body) {
        if (code === 401) return '로그인이 만료되었습니다. 다시 로그인해 주세요. 작성 내용은 복사해서 보관해 주세요.';
        if (code === 403) {
            if (body?.code === 'FORBIDDEN') return '메모를 사용할 권한이 없습니다. 계정 상태를 확인해 주세요.';
            return '사용 권한 또는 요청 인증을 확인할 수 없습니다. 작성 내용을 보관한 뒤 새로고침해 주세요.';
        }
        return body?.message || '요청을 처리하지 못했습니다. 연결 상태를 확인하고 다시 시도해 주세요.';
    }

    window.MemoApi = {request};
})();
