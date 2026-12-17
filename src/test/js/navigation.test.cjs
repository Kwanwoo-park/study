const {test} = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync, readdirSync} = require('node:fs');
const {join} = require('node:path');
const vm = require('node:vm');
const {execFileSync} = require('node:child_process');
const resources = join(__dirname, '../../main/resources');
const source = name => readFileSync(join(resources, 'static/js', name), 'utf8');
const flush = () => new Promise(resolve => setImmediate(resolve));

function loadCommon(context) {
    vm.runInContext(source('common/read.js'), context);
    vm.runInContext(source('common/ringtone.js'), context);
    vm.runInContext(source('common/call-alerts.js'), context);
    vm.runInContext(source('common/common.js'), context);
}

function walk(directory) {
    return readdirSync(directory, {withFileTypes: true})
        .flatMap(entry => entry.isDirectory() ? walk(join(directory, entry.name)) : [join(directory, entry.name)]);
}

function environment() {
    const replaced = [];
    const navigated = [];
    const location = {
        origin: 'https://www.kwanwoo.site',
        get href() { return 'https://www.kwanwoo.site/board/main'; },
        set href(value) { navigated.push(value); },
        replace: value => replaced.push(value),
    };
    const context = vm.createContext({
        URL, URLSearchParams, location,
        localStorage: {getItem: () => 'light'},
        document: {addEventListener() {}, body: {classList: {add() {}}}},
        window: {location, addEventListener() {}},
        alert() {}, console,
    });
    return {context, replaced, navigated};
}

test('standalone pages and the member navigation load the shared theme', () => {
    const common = readFileSync(join(resources, 'templates/fragments/common.html'), 'utf8');
    assert.match(common, /th:fragment="memberNavi[^]*?fragments\/common :: themeScript/);
    assert.match(common, /th:fragment="themeScript"[^>]*src="\/js\/common\/theme\.js/);
    for (const path of walk(resources).filter(p => p.endsWith('.html'))) {
        if (path.replaceAll('\\', '/').includes('/templates/fragments/')) continue;
        const html = readFileSync(path, 'utf8');
        if (!/<body\b/i.test(html) || !/<head\b|headerFragment/i.test(html)) continue;
        assert.match(html, /fragments\/common :: (?:memberNavi|themeScript)|src="\/js\/common\/theme\.js/, path);
    }
});

test('all application scripts parse and only bottom navigation uses location.replace', () => {
    for (const path of walk(resources).filter(p => /\.(?:m?js|html)$/.test(p) && !p.replaceAll('\\', '/').includes('/lib/'))) {
        const normalized = path.replaceAll('\\', '/');
        let text = readFileSync(path, 'utf8');
        if (path.endsWith('.js')) assert.doesNotThrow(() => new vm.Script(text, {filename: path}));
        if (path.endsWith('.mjs')) execFileSync(process.execPath, ['--check', path]);
        if (normalized.endsWith('/js/common/common.js')) {
            text = text.replace(/^function (?:followNavLink|fnDetail|fnNavigationLogout)\([^]*?^\}/gm, '');
        }
        if (normalized.endsWith('/templates/fragments/common.html')) {
            const start = text.indexOf('<nav class="navi">');
            const end = text.indexOf('</nav>', start) + '</nav>'.length;
            const navigation = text.slice(start, end);
            assert.equal(/location\s*\.\s*href\s*=/.test(navigation), false);
            text = text.slice(0, start) + text.slice(end);
        }
        assert.equal(/\blocation\s*\.\s*replace\s*\(/.test(text), false, path);
    }
});

test('the introduction links to the rooftop and password login resumes there', () => {
    const home = readFileSync(join(resources, 'templates/index.html'), 'utf8');
    assert.match(home, /<a [^>]*href="\/playground"[^>]*>옥상 놀이터<\/a>/);

    const {context} = environment();
    context.window.location = {href: 'https://www.kwanwoo.site/member/login?url=/playground'};
    context.document.getElementById = () => ({value: '', addEventListener() {}});
    vm.runInContext(source('member/login.js'), context);
    assert.equal(context.loginDestination(), 'https://www.kwanwoo.site/playground');
});

test('bottom navigation replaces history while profile menus and notification targets preserve it', async () => {
    const {context, replaced, navigated} = environment();
    loadCommon(context);
    const fragment = readFileSync(join(resources, 'templates/fragments/common.html'), 'utf8');
    for (const href of ['/board/main', '/member/search', '/board/write', '/chat/chatList', '/recommendation', '/notification/list']) {
        assert.ok(fragment.includes('data-nav-replace href="' + href + '"'));
        const target = {closest: () => ({href})};
        context.followNavLink({target, button: 0, preventDefault() {}});
        context.followNavLink({target, button: 0, ctrlKey: true, preventDefault: assert.fail});
    }
    context.fnDetail('member@example.test');

    const profile = readFileSync(join(resources, 'templates/member/detail.html'), 'utf8');
    for (const href of ['/report/my', '/admin/report', '/forbidden/list']) {
        assert.ok(profile.includes('href="' + href + '"'));
    }
    context.fnNotificationMove('CHAT', 'room-1');
    context.fnNotificationMove('FAVORITE', 12);
    context.fnNotificationMove('TRAN', '9191000');

    context.fetch = async () => ({json: async () => ({result: 1})});
    context.fnNavigationLogout();
    await flush();

    assert.deepEqual(replaced, ['/board/main', '/member/search', '/board/write', '/chat/chatList',
        '/recommendation', '/notification/list', '/member/detail?email=member@example.test', '/member/login']);
    assert.deepEqual(navigated, ['/chat/chatRoom?roomId=room-1', '/board/view?id=12', '/account/transactions?account=9191000']);
});

test('a successful detail-page deletion replaces the deleted post in history', async () => {
    const {context, replaced, navigated} = environment();
    const messages = [];
    context.alert = message => messages.push(message);
    context.document.getElementById = () => null;
    context.initBoardContent = context.initCommentModal = context.initFavoriteModal = () => {};
    vm.runInContext(source('board/editor.js'), context);
    vm.runInContext(source('board/view.js'), context);
    loadCommon(context);

    context.fetch = async () => ({ok: false, json: async () => ({result: -404})});
    await context.fnDelete(42);
    assert.deepEqual(replaced, []);
    assert.deepEqual(navigated, []);
    assert.deepEqual(messages, ['다시 시도하여주십시오']);

    context.fetch = async (path, request) => {
        assert.equal(path, '/api/board/view/delete?id=42');
        assert.equal(request.method, 'DELETE');
        return {ok: true, json: async () => ({result: 1, email: 'owner+tag@example.test'})};
    };
    await context.fnDelete(42);
    assert.deepEqual(replaced, ['/member/detail?email=owner%2Btag%40example.test']);
    assert.deepEqual(navigated, []);
    assert.equal(messages.at(-1), '삭제가 완료되었습니다');
});

test('settings switches show the confirmed value, block duplicate saves and preserve it on failure', async () => {
    const {context} = environment();
    function control(on, off) {
        const state = {};
        return {
            dataset: {on, off}, state, attributes: {}, listeners: {}, disabled: true,
            getAttribute(name) { return this.attributes[name]; },
            setAttribute(name, value) { this.attributes[name] = value; },
            addEventListener(name, listener) { this.listeners[name] = listener; },
            querySelector() { return state; },
        };
    }
    const menu = control(), toggle = control();
    const profile = control('공개', '비공개'), call = control('허용', '미허용');
    const controls = {navSettingsToggle: toggle, navSettingsMenu: menu,
        'profile-public-switch': profile, 'call-alert-switch': call};
    context.document.getElementById = id => controls[id];
    context.document.querySelector = () => ({classList: {toggle: () => true}});
    let complete, writes = 0, payload;
    context.fetch = (url, options) => {
        if (options.method === 'PATCH') {
            writes++;
            payload = JSON.parse(options.body);
            return new Promise(resolve => { complete = resolve; });
        }
        const data = url.endsWith('/me') ? {visibility: 'PRIVATE'} : {result: 1, enabled: false};
        return Promise.resolve({ok: true, json: async () => data});
    };
    loadCommon(context);
    context.fnInitSettingsMenu();
    toggle.listeners.click({stopPropagation() {}});
    await flush();
    for (const [item, expected, data] of [
        [profile, {visibility: 'PUBLIC'}, {visibility: 'PUBLIC'}],
        [call, {enabled: true}, {enabled: true}],
    ]) {
        assert.equal(item.disabled, false);
        assert.equal(item.state.textContent, item.dataset.off);
        const before = writes;
        const saving = item.listeners.click({currentTarget: item});
        await item.listeners.click({currentTarget: item});
        assert.equal(writes, before + 1);
        assert.deepEqual(payload, expected);
        assert.equal(item.disabled, true);
        assert.equal(item.getAttribute('aria-checked'), 'false');
        complete({ok: true, json: async () => ({result: 1, ...data})});
        await saving;
        assert.equal(item.getAttribute('aria-checked'), 'true');
        assert.equal(item.state.textContent, item.dataset.on);
        const failed = item.listeners.click({currentTarget: item});
        complete({ok: false, json: async () => ({result: -1})});
        await failed;
        assert.equal(item.getAttribute('aria-checked'), 'true');
        assert.equal(item.disabled, false);
    }
});

test('password recovery navigates only after server email verification and stores the proof', async () => {
    const {context, replaced, navigated} = environment();
    const elements = new Map();
    const stored = new Map();
    context.sessionStorage = {setItem: (key, value) => stored.set(key, value)};
    context.document.getElementById = id => {
        if (!elements.has(id)) elements.set(id, {value: 'member@example.test', classList: {remove() {}}, listeners: {},
            addEventListener(type, handler) { this.listeners[type] = handler; }});
        return elements.get(id);
    };
    context.fetch = async (url, request) => {
        assert.equal(url, '/api/mail/verify');
        assert.equal(JSON.parse(request.body).email, 'member@example.test');
        return {ok: true, json: async () => ({status: 'ok', verificationToken: 'verified-token'})};
    };
    vm.runInContext(source('member/email_find.js'), context);
    await elements.get('find').listeners.click();
    assert.deepEqual(navigated, ['/member/updatePassword/member%40example.test']);
    assert.deepEqual(replaced, []);
    assert.equal(JSON.parse(stored.get('passwordRecoveryVerification')).token, 'verified-token');
});
