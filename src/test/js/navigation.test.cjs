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

test('site pages use the shared theme and the standalone alley game keeps its own palette', () => {
    const common = readFileSync(join(resources, 'templates/fragments/common.html'), 'utf8');
    assert.match(common, /th:fragment="memberNavi[^]*?fragments\/common :: themeScript/);
    assert.match(common, /th:fragment="themeScript"[^>]*src="\/js\/common\/theme\.js/);
    for (const path of walk(resources).filter(p => p.endsWith('.html'))) {
        if (path.replaceAll('\\', '/').includes('/templates/fragments/')) continue;
        const html = readFileSync(path, 'utf8');
        if (path === join(resources, 'games/alley.html')) {
            // The game owns the entire canvas and must not load the site's light/dark switch.
            assert.ok(/color-scheme:\s*dark\b/.test(html));
            assert.ok(!/<script\b[^>]*\bsrc\s*=/i.test(html));
            continue;
        }
        if (!/<body\b/i.test(html) || !/<head\b|headerFragment/i.test(html)) continue;
        assert.match(html, /fragments\/common :: (?:memberNavi|themeScript)|src="\/js\/common\/theme\.js/, path);
    }
});

test('all application scripts parse and only navigation and legacy workspace links replace history', () => {
    for (const path of walk(resources).filter(p => /\.(?:m?js|html)$/.test(p) && !p.replaceAll('\\', '/').includes('/lib/'))) {
        const normalized = path.replaceAll('\\', '/');
        let text = readFileSync(path, 'utf8');
        if (path.endsWith('.js')) assert.doesNotThrow(() => new vm.Script(text, {filename: path}));
        if (path.endsWith('.mjs')) execFileSync(process.execPath, ['--check', path]);
        if (normalized.endsWith('/js/common/common.js')) {
            text = text.replace(/^function (?:followNavLink|fnDetail|fnNavigationLogout)\([^]*?^\}/gm, '');
        }
        if (normalized.endsWith('/js/studio/work.js')) {
            text = text.replace("location.replace('/admin/operations' + query);", '')
                .replace("location.replace(moved[key]);", '');
        }
        if (normalized.endsWith('/templates/fragments/common.html')) {
            const start = text.indexOf('<nav class="navi"');
            assert.notEqual(start, -1);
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

test('password login respects Retry-After for the submitted account only', async () => {
    const {context} = environment();
    const elements = {};
    context.document.getElementById = id => elements[id] ??= {
        value: '', textContent: id === 'login' ? '로그인' : '',
        addEventListener(name, listener) { this[name] = listener; }
    };
    let now = 10000, tick, requests = 0;
    context.Date = {now: () => now};
    context.setTimeout = fn => { tick = fn; return 1; };
    context.clearTimeout = () => { tick = null; };
    context.fetch = async () => {
        requests++;
        return {status: 429, headers: new Map([['Retry-After', '900']]), json: async () => ({message: '로그인 5회 실패'})};
    };
    vm.runInContext(source('member/login.js'), context);
    const submit = () => elements['login-form'].submit({preventDefault() {}});
    elements.email.value = 'member@example.test';
    await submit();
    assert.equal(elements.login.disabled, true);
    assert.match(elements.login.textContent, /15분/);
    await submit();
    assert.equal(requests, 1);
    elements.email.value = 'other@example.test';
    elements.email.input();
    assert.equal(elements.login.disabled, false);
    elements.email.value = 'MEMBER@example.test';
    elements.email.input();
    assert.equal(elements.login.disabled, true);
    now += 900000;
    tick();
    assert.equal(elements.login.disabled, false);
    assert.equal(elements.login.textContent, '로그인');
    assert.equal(requests, 1);
});

test('the records shortcut and studio never highlight the same monthly screen together', () => {
    const {context} = environment();
    loadCommon(context);
    let changed;
    context.window.addEventListener = (name, handler) => { if (name === 'hashchange') changed = handler; };
    const links = ['/studio', '/memos'].map(pathname => ({
        pathname, search: '',
        hasAttribute(name) { return name === 'data-records-open' && pathname === '/memos'; },
        setAttribute(name, value) { this[name] = value; },
        removeAttribute(name) { delete this[name]; }
    }));
    const nav = {querySelectorAll: () => links, addEventListener() {}};
    const banner = {querySelector: () => ({addEventListener() {}})};
    Object.assign(context.location, {pathname: '/studio', search: '?review=1', hash: '#month'});
    context.document.querySelector = selector => selector === '.navi' ? nav : null;
    context.document.getElementById = id => id === 'notification-banner' ? banner : null;
    context.initNotificationUi();
    assert.deepEqual(links.map(link => link['aria-current']), [undefined, 'page']);
    context.location.hash = '#tasks';
    changed();
    assert.deepEqual(links.map(link => link['aria-current']), ['page', undefined]);
});

test('shared styles hide closed dialogs even on pages with the Bootstrap display reset', () => {
    const css = readFileSync(join(resources, 'static/css/common/common.css'), 'utf8');
    assert.ok(/^dialog:not\(\[open\]\)\s*\{[^}]*display:\s*none\b/m.test(css));
});

test('the records menu stays on the current page and marks the active section', () => {
    const {context, replaced, navigated} = environment();
    loadCommon(context);
    let opened, active;
    const items = ['/memos', '/diary/list', '/todo/week', '/studio?review=1#month'].map(href => ({
        getAttribute: () => href, setAttribute: () => active = href, removeAttribute() {}
    }));
    context.document.getElementById = id => id === 'records-menu' && {
        showModal() { opened = true; }, querySelectorAll: () => items
    };
    for (const [path, expected] of [
        ['/board/main', undefined],
        ['/diary/write?id=7', '/diary/list'],
        ['/todo/week?weeksAgo=2', '/todo/week'],
        ['/studio?review=1#month', '/studio?review=1#month'],
    ]) {
        opened = false;
        active = undefined;
        const {pathname, search, hash} = new URL(path, context.location.origin);
        Object.assign(context.location, {pathname, search, hash});
        context.followNavLink({
            target: {closest: () => ({dataset: {recordsOpen: ''}, href: '/memos'})}, button: 0, preventDefault() {}
        });
        assert.equal(opened, true);
        assert.equal(active, expected);
    }
    assert.deepEqual(replaced, []);
    context.fnNotificationMove('ADMIN', '/admin/operations');
    assert.deepEqual(navigated, ['/admin/operations']);
});

test('personal shortcuts stay in the sidebar without duplicating the profile menu', () => {
    const common = readFileSync(join(resources, 'templates/fragments/common.html'), 'utf8');
    const profile = readFileSync(join(resources, 'templates/member/detail.html'), 'utf8');
    const menu = profile.match(/<div class="profileActionMenu">([^]*?)<\/div>/)[1];
    const sidebar = [...common.matchAll(/<a [^>]*\bnav-work\b[^>]*href="([^"]+)"/g)].map(match => match[1]);
    assert.deepEqual(sidebar, ['/studio', '/todo', '/memos']);
    for (const href of sidebar) assert.ok(!menu.includes('href="' + href + '"'), href);
});

test('bottom navigation replaces history while profile menus and notification targets preserve it', async () => {
    const {context, replaced, navigated} = environment();
    loadCommon(context);
    const fragment = readFileSync(join(resources, 'templates/fragments/common.html'), 'utf8');
    for (const href of ['/board/main', '/search', '/board/write', '/chat/chatList', '/recommendation', '/notification/list']) {
        assert.ok(fragment.includes('data-nav-replace href="' + href + '"'));
        const target = {closest: () => ({href})};
        context.followNavLink({target, button: 0, preventDefault() {}});
        context.followNavLink({target, button: 0, ctrlKey: true, preventDefault: assert.fail});
    }
    context.fnDetail('member@example.test');

    const profile = readFileSync(join(resources, 'templates/member/detail.html'), 'utf8');
    for (const href of ['/report/my', '/admin/report']) {
        assert.ok(profile.includes('href="' + href + '"'));
    }
    context.fnNotificationMove('CHAT', 'room-1');
    context.fnNotificationMove('FAVORITE', 12);
    context.fnNotificationMove('TRAN', '9191000');

    context.fetch = async () => ({json: async () => ({result: 1})});
    context.fnNavigationLogout();
    await flush();

    assert.deepEqual(replaced, ['/board/main', '/search', '/board/write', '/chat/chatList',
        '/recommendation', '/notification/list', '/member/detail?email=member@example.test', '/member/login']);
    assert.deepEqual(navigated, ['/chat/chatRoom?roomId=room-1', '/board/view?id=12', '/account/transactions?account=9191000']);
});

test('post details initialize the shared reaction control from the rendered attributes', () => {
    const {context} = environment();
    const placeholder = {
        dataset: {id: '43', mine: '👍', author: '8'},
        replaceWith(control) { this.control = control; },
    };
    context.document.getElementById = id => id === 'detailReaction' ? placeholder : null;
    context.boardReactionControl = (...args) => args;
    context.initBoardContent = context.initCommentModal = context.initFavoriteModal = () => {};
    vm.runInContext(source('board/editor.js'), context);
    vm.runInContext(source('board/view.js'), context);
    assert.deepEqual(placeholder.control, ['43', '👍', '8']);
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

function control(on, off) {
    const state = {};
    const classes = new Set();
    return {
        dataset: {on, off}, state, attributes: {}, listeners: {}, disabled: true,
        classList: {
            add: name => classes.add(name), remove: name => classes.delete(name), contains: name => classes.has(name),
            toggle(name) { if (!classes.delete(name)) classes.add(name); return classes.has(name); },
        },
        getAttribute(name) { return this.attributes[name]; },
        setAttribute(name, value) { this.attributes[name] = value; },
        addEventListener(name, listener) { this.listeners[name] = listener; },
        querySelector() { return state; },
        click() { this.listeners.click({currentTarget: this}); },
        focus() { this.focused = true; },
    };
}

test('record links dismiss the dialog even when only the monthly review hash changes', () => {
    const {context} = environment();
    loadCommon(context);
    const records = control();
    records.open = false;
    records.showModal = () => { records.open = true; };
    records.close = () => { records.open = false; };
    records.querySelectorAll = () => [];
    const controls = {navSettingsToggle: control(), navSettingsMenu: control(), 'records-menu': records};
    context.document.getElementById = id => controls[id];
    context.document.querySelector = () => control();
    const events = {};
    context.window.addEventListener = (name, handler) => { events[name] = handler; };
    Object.assign(context.location, {pathname: '/studio', search: '?review=1', hash: '#tasks'});
    context.fnInitSettingsMenu();
    assert.equal(records.open, false);
    const open = () => context.followNavLink({
        target: {closest: () => ({dataset: {recordsOpen: ''}})}, button: 0, preventDefault() {},
    });
    open();
    assert.equal(records.open, true);
    records.listeners.click({target: {closest: () => ({href: '/studio?review=1#month'})}});
    assert.equal(records.open, false);
    open();
    events.pagehide({persisted: true});
    assert.equal(records.open, false);
});

test('leaving a profile closes its menu and clears the expanded state', () => {
    const {context} = environment();
    const events = {};
    context.window.addEventListener = (name, handler) => { events[name] = handler; };
    const actions = control(), toggle = control();
    context.document.querySelector = name => ({'.profileActions': actions, '.profileMenuToggle': toggle})[name] || control();
    for (const type of ['MemberBoard', 'Comment', 'Favorite', 'Follower', 'Following']) {
        context['init' + type + 'Modal'] = () => {};
    }
    vm.runInContext(source('member/profile.js'), context);
    toggle.listeners.click({stopPropagation() {}});
    assert.equal(actions.classList.contains('open'), true);
    events.pagehide({persisted: true});
    assert.equal(actions.classList.contains('open'), false);
    assert.equal(toggle.getAttribute('aria-expanded'), 'false');
});

test('leaving a board dismisses the share dialog unless a send is in progress', () => {
    const {context} = environment();
    const events = {};
    context.window.addEventListener = (name, handler) => { events[name] = handler; };
    const share = control(), close = control();
    share.close = () => { share.open = false; };
    context.document.getElementById = id => ({'board-share': share, 'board-share-close': close})[id] || control();
    vm.runInContext(source('board/share.js'), context);
    share.open = true;
    close.disabled = true;
    events.pagehide({persisted: true});
    assert.equal(share.open, true);
    close.disabled = false;
    events.pagehide({persisted: true});
    assert.equal(share.open, false);
});

test('mobile keeps five actions, opens preferences from More and restores the sidebar on resize', () => {
    const {context} = environment();
    loadCommon(context);
    const fragment = readFileSync(join(resources, 'templates/fragments/common.html'), 'utf8');
    const links = [...fragment.matchAll(/<a [^>]*data-nav-replace[^>]*href="([^"]+)"/g)]
        .map(([tag, href]) => ({href, hasAttribute: name => tag.includes(name)}));
    const settings = control(), toggle = control(), menu = control(), preferences = control(), back = control();
    const alerts = links.find(item => item.href === '/notification/list');
    const memo = links.find(item => item.href === '/memos');
    const write = links.find(item => item.href === '/board/write');
    const rail = settings.parentElement = {
        children: [...links.slice(0, -1), settings, links.at(-1)],
        querySelector: selector => ({'.notification-dot': alerts, '.nav-records': memo, '.nav-write': write})[selector],
        append(...items) { this.children = items; shortcuts.children = [preferences]; },
    };
    settings.hasAttribute = () => false;
    alerts.before = item => {
        rail.children = rail.children.filter(child => child !== item);
        rail.children.splice(rail.children.indexOf(alerts), 0, item);
    };
    const shortcuts = {
        children: [preferences],
        prepend(...items) {
            rail.children = rail.children.filter(child => !items.includes(child));
            this.children.unshift(...items);
        },
    };
    const controls = {navSettingsToggle: toggle, navSettingsMenu: menu, navMoreLinks: shortcuts,
        navPreferencesOpen: preferences, navPreferencesBack: back};
    const media = {matches: true, addEventListener(type, listener) { this[type] = listener; }};
    context.window.matchMedia = () => media;
    context.window.addEventListener = (type, listener) => { context.window[type] = listener; };
    context.document.querySelector = () => settings;
    context.document.getElementById = id => controls[id];
    context.document.addEventListener = (type, listener) => { context.document[type] = listener; };
    let loads = 0;
    context.fnLoadMemberVisibility = () => loads++;
    vm.runInContext('callAlerts.loadPreference = () => {}', context);
    const original = [...rail.children];
    context.fnInitSettingsMenu();
    const primary = ['/board/main', '/chat/chatList', '/board/write', '/notification/list', '더보기'];
    assert.deepEqual(rail.children.map(item => item.href ?? '더보기'), primary);
    assert.deepEqual(shortcuts.children.slice(0, 5).map(item => item.href),
        ['/memos', '/search', '/recommendation', '/studio', '/todo']);
    assert.match(shortcuts.children[5].href, /\/member\/detail/);
    assert.equal(shortcuts.children[6], preferences);
    toggle.click();
    assert.equal(toggle.getAttribute('aria-expanded'), 'true');
    assert.equal(loads, 0);
    preferences.click();
    assert.equal(loads, 1);
    assert.equal(menu.classList.contains('show-preferences'), true);
    context.document.keydown({key: 'Escape'});
    assert.equal(menu.classList.contains('show-preferences'), false);
    assert.equal(preferences.focused, true);
    context.window.pagehide({persisted: true});
    assert.equal(menu.getAttribute('aria-hidden'), 'true');
    assert.equal(toggle.getAttribute('aria-expanded'), 'false');
    toggle.click();
    context.document.keydown({key: 'Escape'});
    assert.equal(toggle.getAttribute('aria-expanded'), 'false');
    toggle.click();
    media.matches = false;
    media.change();
    assert.equal(menu.getAttribute('aria-hidden'), 'true');
    assert.deepEqual(rail.children, original);
    media.matches = true;
    media.change();
    assert.deepEqual(rail.children.map(item => item.href ?? '더보기'), primary);
    assert.equal(shortcuts.children.length, 7);
});

test('settings switches show the confirmed value, block duplicate saves and preserve it on failure', async () => {
    const {context} = environment();
    const menu = control(), toggle = control();
    const profile = control('공개', '비공개'), call = control('허용', '미허용');
    const controls = {navSettingsToggle: toggle, navSettingsMenu: menu,
        'profile-public-switch': profile, 'call-alert-switch': call};
    context.document.getElementById = id => controls[id];
    context.document.querySelector = () => control();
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
