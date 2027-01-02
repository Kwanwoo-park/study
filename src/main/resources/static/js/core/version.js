// The version is pinned to the document. Never replace it with a newer API response.
(() => {
    const version = document.currentScript?.dataset?.version;
    const valid = value => /^[1-9]\d{0,14}$/.test(value);
    if (!valid(version) || window.StudyVersion || location.protocol === 'file:') return;

    const clientHeader = 'X-Study-Client-Version';
    const serverHeader = 'X-Study-Version';
    const send = window.fetch.bind(window);
    let notified = Number(version);
    let lastSeen = 0;
    let pending;
    let timer;

    function refresh() {
        // A form error or preview may be a POST response. Never repeat the submission.
        const path = document.querySelector('main[data-refresh-url]')?.dataset.refreshUrl;
        if (path && local(path)) location.replace(path);
        else location.reload();
    }

    function showNotice() {
        if (document.getElementById('study-update-notice')) return;
        const notice = document.createElement('div');
        notice.id = 'study-update-notice';
        notice.setAttribute('role', 'status');
        notice.setAttribute('aria-live', 'polite');
        notice.setAttribute('style', 'position:fixed;z-index:2147483647;right:16px;bottom:calc(16px + env(safe-area-inset-bottom,0px));' +
            'box-sizing:border-box;width:min(375px,calc(100vw - 32px));padding:18px;border:1px solid #42516a;border-radius:16px;' +
            'background:#182338;color:#fff;box-shadow:0 8px 32px #0003;text-align:left;font:14px/1.5 system-ui,sans-serif');
        const title = document.createElement('strong');
        title.textContent = '새 버전이 있습니다';
        const text = document.createElement('p');
        text.textContent = '작성 중인 내용을 저장한 뒤 새로고침해 주세요.';
        text.setAttribute('style', 'margin:5px 0 14px;color:#e0e7f4;font:inherit');
        function button(label, colors, action) {
            const node = document.createElement('button');
            node.type = 'button';
            node.textContent = label;
            node.setAttribute('style', 'font:inherit;font-weight:600;cursor:pointer;border:0;border-radius:9px;' +
                'margin-right:8px;padding:9px 16px;min-height:42px;' + colors);
            node.addEventListener('click', action);
            return node;
        }
        // A modal dialog makes the rest of the document inert, regardless of z-index.
        function attach() {
            const dialog = document.activeElement?.closest('dialog[open]') || document.querySelector('dialog[open]');
            const host = dialog || document.fullscreenElement || document.body;
            if (notice.parentElement !== host) host.append(notice);
        }
        const events = new AbortController();
        for (const event of ['focusin', 'close', 'fullscreenchange']) {
            document.addEventListener(event, attach, {capture: true, signal: events.signal});
        }
        notice.append(title, text,
            button('새로고침', 'background:#fff;color:#172238', refresh),
            button('나중에', 'background:#35425b;color:white', () => {
                events.abort();
                notice.remove();
            }));
        attach();
    }

    function observe(server) {
        if (!valid(server)) return;
        lastSeen = Date.now();
        if (Number(server) <= notified) return;
        notified = Number(server);
        if (document.body) showNotice();
        else document.addEventListener('DOMContentLoaded', showNotice, {once: true});
    }

    function local(url) {
        return new URL(url, document.baseURI).origin === location.origin;
    }

    // Install before web-write.js so CSRF and payment approval requests are covered too.
    window.fetch = async (input, init) => {
        const request = input instanceof Request ? input : null;
        if (!local(request?.url ?? input) || (init?.mode ?? request?.mode) === 'no-cors') {
            return send(input, init);
        }
        const headers = new Headers(init?.headers ?? request?.headers);
        headers.set(clientHeader, version);
        const response = await send(input, {...init, headers});
        if (!response.url || local(response.url)) observe(response.headers.get(serverHeader));
        return response;
    };

    const xhr = window.XMLHttpRequest?.prototype;
    if (xhr) {
        const open = xhr.open;
        function loaded() {
            if (this.responseURL && local(this.responseURL)) observe(this.getResponseHeader(serverHeader));
        }
        xhr.open = function (method, url, ...args) {
            open.call(this, method, url, ...args);
            if (local(url)) {
                this.setRequestHeader(clientHeader, version);
                this.addEventListener('load', loaded, {once: true});
            }
        };
    }

    // EventSource and WebSocket do not expose response headers. Probe a static resource
    // on return and during long, visible sessions without consuming the API read budget.
    function check() {
        if (document.hidden || document.getElementById('study-update-notice')) return;
        pending ??= window.fetch('/js/core/version.js', {
            method: 'HEAD', cache: 'no-store', redirect: 'error', signal: window.AbortSignal?.timeout?.(10000)
        })
            .catch(() => {}) // Going offline must not interrupt the current screen.
            .finally(() => { pending = null; });
        return pending;
    }
    function checkIfQuiet() {
        if (Date.now() - lastSeen > 30000) return check();
    }
    window.StudyVersion = Object.freeze({version, check: checkIfQuiet});
    window.addEventListener('pageshow', event => {
        if (event.persisted) check();
        else checkIfQuiet();
        timer = window.setInterval(checkIfQuiet, 300000);
    });
    window.addEventListener('pagehide', () => window.clearInterval(timer));
    window.addEventListener('online', check);
    document.addEventListener('visibilitychange', checkIfQuiet);
})();
