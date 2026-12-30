// Always call the current fetch implementation so web-write.js still owns write protection.
(() => {
    function jsonHeaders(supplied) {
        const headers = typeof supplied?.[Symbol.iterator] === 'function'
            ? Object.fromEntries(supplied) : {...supplied};
        if (!Object.keys(headers).some(key => key.toLowerCase() === 'content-type')) {
            headers['Content-Type'] = 'application/json; charset=utf-8';
        }
        return headers;
    }

    // Only retry short read limits. Never replay a write.
    function canRetry(method, response) {
        return method.toUpperCase() === 'GET'
            && response.status === 429
            && response.headers?.get('Retry-After') === '1';
    }

    async function request(url, {retryBurst = false, jsonBody, ...options} = {}) {
        if (jsonBody !== undefined) {
            if (options.body != null) throw new TypeError('body와 jsonBody 중 하나만 지정해 주세요.');
            options.headers = jsonHeaders(options.headers);
            options.body = JSON.stringify(jsonBody);
        }
        const response = await fetch(url, options);
        if (!retryBurst || !canRetry(options.method ?? url?.method ?? 'GET', response)) return response;

        await new Promise(resolve => setTimeout(resolve, 1000));
        options.signal?.throwIfAborted();
        return fetch(url, options);
    }

    async function parseResponse(response) {
        if (response.status === 204 || response.status === 205) return null;
        try {
            if (typeof response.text !== 'function') return await response.json();
            const text = await response.text();
            return text ? JSON.parse(text) : null;
        } catch (error) {
            if (error.name === 'AbortError') throw error;
            if (response.ok) throw new Error('서버 응답을 확인해 주세요.', {cause: error});
            // An error response can contain HTML. Keep its HTTP status for the caller.
            return null;
        }
    }

    async function json(url, options = {}, {checkResult = false, fallback} = {}) {
        const response = await request(url, options);
        const data = await parseResponse(response);
        if (!response.ok || (checkResult && data?.result < 0)) {
            const message = data?.message || (response.status === 401 ? '로그인이 필요해요.' : fallback)
                || (response.ok ? '조회 실패' : '조회 실패 (' + response.status + ')');
            throw Object.assign(new Error(message), {status: response.status, data});
        }
        return data;
    }

    function getJson(url, options = {}) {
        return json(url, {credentials: 'include', ...options, method: 'GET'}, {checkResult: true});
    }
    // A scope belongs to one search box, panel or dialog. Retire its previous read on change.
    function latestRead() {
        let controller;
        function cancel() {
            controller?.abort();
            controller = null;
        }
        return {
            start() {
                cancel();
                controller = new AbortController();
                return controller.signal;
            },
            cancel,
            finish(signal) {
                if (controller?.signal === signal) controller = null;
            },
            get active() { return Boolean(controller); },
        };
    }

    globalThis.StudyClient = Object.freeze({request, json, getJson, latestRead});
})();
