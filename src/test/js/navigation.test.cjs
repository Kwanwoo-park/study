const {test} = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync, readdirSync} = require('node:fs');
const {join} = require('node:path');
const vm = require('node:vm');
const resources = join(__dirname, '../../main/resources');
const source = name => readFileSync(join(resources, 'static/js', name), 'utf8');
const flush = () => new Promise(resolve => setImmediate(resolve));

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

test('all application scripts parse and only bottom navigation uses location.replace', () => {
    for (const path of walk(resources).filter(p => /\.(?:js|html)$/.test(p) && !p.includes('/lib/'))) {
        let text = readFileSync(path, 'utf8');
        if (path.endsWith('.js')) assert.doesNotThrow(() => new vm.Script(text, {filename: path}));
        if (path.endsWith('/js/common/common.js')) {
            text = text.replace(/^function (?:fnMain|fnSearch|fnWrite|fnChatting|fnNotification|fnDetail|fnNavigationLogout)\([^]*?^\}/gm, '');
        }
        if (path.endsWith('/templates/fragments/common.html')) {
            const start = text.indexOf('<nav class="navi">');
            const end = text.indexOf('</nav>', start) + '</nav>'.length;
            const navigation = text.slice(start, end);
            assert.equal(/location\s*\.\s*href\s*=/.test(navigation), false);
            text = text.slice(0, start) + text.slice(end);
        }
        assert.equal(/\blocation\s*\.\s*replace\s*\(/.test(text), false, path);
    }
});

test('bottom navigation replaces history while profile menus and notification targets preserve it', async () => {
    const {context, replaced, navigated} = environment();
    vm.runInContext(source('common/common.js'), context);
    context.fnMain();
    context.fnSearch();
    context.fnWrite();
    context.fnChatting();
    context.fnNotification();
    context.fnDetail('member@example.test');

    context.fnMyReports();
    context.fnReportApply();
    context.fnForbidden();
    context.fnNotificationMove('CHAT', 'room-1');
    context.fnNotificationMove('FAVORITE', 12);
    context.fnNotificationMove('TRAN', '9191000');

    context.fetch = async () => ({json: async () => ({result: 1})});
    context.fnNavigationLogout();
    await flush();

    assert.deepEqual(replaced, ['/board/main', '/member/search', '/board/write', '/chat/chatList',
        '/notification/list', '/member/detail?email=member@example.test', '/member/login']);
    assert.deepEqual(navigated, ['/report/my', '/admin/report', '/forbidden/list',
        '/chat/chatRoom?roomId=room-1', '/board/view?id=12', '/account/transactions?account=9191000']);
});

test('a successful detail-page deletion replaces the deleted post in history', async () => {
    const {context, replaced, navigated} = environment();
    const messages = [];
    context.alert = message => messages.push(message);
    context.document.getElementById = () => null;
    context.initBoardContent = context.initCommentModal = context.initFavoriteModal = () => {};
    vm.runInContext(source('board/view.js'), context);
    vm.runInContext(source('common/common.js'), context);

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

test('profile visibility highlights the saved choice and waits for confirmation before switching', async () => {
    const {context} = environment();
    function control() {
        return {
            attributes: {}, listeners: {},
            setAttribute(name, value) { this.attributes[name] = value; },
            addEventListener(name, listener) { this.listeners[name] = listener; },
        };
    }
    const toggle = control(), menu = control();
    const choices = ['PUBLIC', 'PRIVATE'].map(visibility => ({
        ...control(), dataset: {visibility}, disabled: false,
    }));
    let open = false;
    const settings = {classList: {toggle: () => open = !open, remove: () => open = false}};
    context.document.querySelector = () => settings;
    context.document.querySelectorAll = selector => {
        assert.equal(selector, '.nav-settings-choices button[data-visibility]');
        return choices;
    };
    context.document.getElementById = id => ({navSettingsToggle: toggle, navSettingsMenu: menu})[id];
    let finishSave;
    context.fetch = (url, options) => {
        assert.equal(options.credentials, 'include');
        if (url === '/api/mobile/auth/me') {
            assert.equal(options.cache, 'no-store');
            return Promise.resolve({ok: true, json: async () => ({visibility: 'PRIVATE'})});
        }
        assert.equal(url, '/api/member/visibility');
        assert.equal(options.method, 'PATCH');
        return new Promise(resolve => { finishSave = resolve; });
    };
    vm.runInContext(source('common/common.js'), context);
    context.fnInitSettingsMenu();
    toggle.listeners.click({stopPropagation() {}});
    await flush();
    const pressed = () => choices.map(choice => choice.attributes['aria-pressed']);
    assert.deepEqual(pressed(), ['false', 'true']);

    const saving = context.fnSetMemberVisibility('PUBLIC');
    assert.ok(choices.every(choice => choice.disabled));
    assert.deepEqual(pressed(), ['false', 'true']);
    finishSave({ok: true, json: async () => ({result: 1, visibility: 'PUBLIC'})});
    await saving;
    assert.deepEqual(pressed(), ['true', 'false']);
    assert.equal(menu.attributes['aria-hidden'], 'false');

    const failed = context.fnSetMemberVisibility('PRIVATE');
    finishSave({ok: false, json: async () => ({result: -1})});
    await failed;
    assert.deepEqual(pressed(), ['true', 'false']);
    assert.ok(choices.every(choice => !choice.disabled));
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
