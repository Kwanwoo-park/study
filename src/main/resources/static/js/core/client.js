// Always call the current fetch implementation so web-write.js still owns write protection.
(() => {
    async function request(url, {retryBurst = false, jsonBody, ...options} = {}) {
        if (jsonBody !== undefined) {
            if (options.body != null) throw new TypeError('body와 jsonBody 중 하나만 지정해 주세요.');
            const supplied = options.headers;
            const headers = typeof supplied?.[Symbol.iterator] === 'function'
                ? Object.fromEntries(supplied) : {...supplied};
            if (!Object.keys(headers).some(key => key.toLowerCase() === 'content-type')) {
                headers['Content-Type'] = 'application/json; charset=utf-8';
            }
            options.headers = headers;
            options.body = JSON.stringify(jsonBody);
        }
        const response = await fetch(url, options);
        // A short burst limit is the only automatic retry. Never replay a write.
        if (!retryBurst || (options.method ?? url?.method ?? 'GET').toUpperCase() !== 'GET'
            || response.status !== 429 || response.headers?.get('Retry-After') !== '1') return response;
        await new Promise(resolve => setTimeout(resolve, 1000));
        options.signal?.throwIfAborted();
        return fetch(url, options);
    }

    async function json(url, options = {}, {checkResult = false, fallback} = {}) {
        const response = await request(url, options);
        let data = null;
        if (response.status !== 204 && response.status !== 205) {
            try {
                if (typeof response.text === 'function') {
                    const text = await response.text();
                    if (text) data = JSON.parse(text);
                } else {
                    data = await response.json();
                }
            } catch (error) {
                if (error.name === 'AbortError') throw error;
                if (response.ok) throw new Error('서버 응답을 확인해 주세요.', {cause: error});
            }
        }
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
