const {test} = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync, globSync} = require('node:fs');
const {join} = require('node:path');
const vm = require('node:vm');
const {execFileSync} = require('node:child_process');
const scripts = join(__dirname, '../../main/resources/static/js');
const source = name => readFileSync(join(scripts, name), 'utf8');
const flush = () => new Promise(resolve => setImmediate(resolve));

function loadCommon(context) {
    vm.runInContext(source('core/client.js'), context);
    for (const script of ['read', 'ringtone', 'call-alerts', 'common']) {
        vm.runInContext(source('common/' + script + '.js'), context);
    }
}

function environment() {
    const events = {};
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
        window: {location, addEventListener(name, handler) { events[name] = handler; }},
        alert() {}, console,
    });
    return {context, replaced, navigated, events};
}

test('application scripts parse', () => {
    const modules = [];
    for (const file of globSync('**/*.{js,mjs}', {cwd: scripts, exclude: ['lib/**']})) {
        if (file.endsWith('.mjs')) modules.push(file);
        else new vm.Script(source(file), {filename: file});
    }

    // Parse all modules without executing them or launching Node for every file.
    execFileSync(process.execPath, ['--experimental-vm-modules', '--disable-warning=ExperimentalWarning', '-e', `
        const {SourceTextModule} = require('node:vm');
        const {readFileSync} = require('node:fs');
        for (const file of process.argv.slice(1)) {
            try { new SourceTextModule(readFileSync(file, 'utf8'), {identifier: file}); }
            catch (error) { throw new Error(file, {cause: error}); }
        }
    `, ...modules], {cwd: scripts});
});

test('password login only resumes a destination on the same site', () => {
    const origin = 'https://www.kwanwoo.site';
    for (const [target, expected] of [['/playground', origin + '/playground'], ['//external.test', '/board/main']]) {
        const {context} = environment();
        context.window.location = {href: origin + '/member/login?url=' + encodeURIComponent(target)};
        context.document.getElementById = () => ({value: '', addEventListener() {}});
        vm.runInContext(source('core/client.js'), context);
        vm.runInContext(source('member/login.js'), context);
        assert.equal(context.loginDestination(), expected);
    }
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
    vm.runInContext(source('core/client.js'), context);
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
    const {context, events} = environment();
    loadCommon(context);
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
    events.hashchange();
    assert.deepEqual(links.map(link => link['aria-current']), ['page', undefined]);
    Object.assign(context.location, {pathname: '/collection', search: '', hash: ''});
    context.initNotificationUi();
    assert.deepEqual(links.map(link => link['aria-current']), ['page', undefined]);
});

test('the records menu stays on the current page and marks the active section', () => {
    const {context, replaced, events} = environment();
    loadCommon(context);
    const records = control(), shortcut = control();
    let active;
    const items = ['/memos', '/diary/list', '/todo/week', '/studio?review=1#month'].map(href => ({
        getAttribute: () => href, setAttribute: () => active = href, removeAttribute() {}
    }));
    records.showModal = () => { records.open = true; };
    records.close = () => { records.open = false; };
    records.querySelectorAll = () => items;
    const controls = {navSettingsToggle: control(), navSettingsMenu: control(), 'records-menu': records};
    context.document.getElementById = id => controls[id];
    context.document.querySelector = selector => selector === '.record-open' ? shortcut : control();
    context.fnInitSettingsMenu();
    for (const [path, expected] of [
        ['/board/main', undefined],
        ['/diary/write?id=7', '/diary/list'],
        ['/todo/week?weeksAgo=2', '/todo/week'],
        ['/studio?review=1#month', '/studio?review=1#month'],
    ]) {
        active = undefined;
        const {pathname, search, hash} = new URL(path, context.location.origin);
        Object.assign(context.location, {pathname, search, hash});
        if (pathname === '/diary/write') {
            shortcut.listeners.click({preventDefault() {}});
            records.listeners.click({defaultPrevented: true, target: {closest: () => ({href: '/memos'})}});
        } else {
            context.followNavLink({
                target: {closest: () => ({dataset: {recordsOpen: ''}, href: '/memos'})}, button: 0, preventDefault() {}
            });
        }
        assert.equal(records.open, true);
        assert.equal(active, expected);
        if (hash) records.listeners.click({target: {closest: () => ({href: expected})}});
        else events.pagehide({persisted: true});
        assert.equal(records.open, false);
    }
    assert.deepEqual(replaced, []);
});

test('navigation replaces history while notification links preserve it', async () => {
    const {context, replaced, navigated} = environment();
    loadCommon(context);
    const target = {closest: () => ({href: '/chat/chatList'})};
    context.followNavLink({target, button: 0, preventDefault() {}});
    context.followNavLink({target, button: 0, ctrlKey: true, preventDefault: assert.fail});
    context.fnDetail('member@example.test');
    context.fnNotificationMove('CHAT', 'room-1');
    context.fnNotificationMove('FAVORITE', 12);
    context.fnNotificationMove('FOLLOW', null);
    context.fnNotificationMove('COMMENT', '12', null, 34);
    context.fnNotificationMove('REPLY', '12', null, 34, 56);
    context.fnNotificationMove('TRAN', '9191000');
    context.fnNotificationMove('ADMIN', '/admin/operations');

    context.fetch = async () => ({json: async () => ({result: 1})});
    context.fnNavigationLogout();
    await flush();

    assert.deepEqual(replaced, ['/chat/chatList', '/member/detail?email=member@example.test', '/member/login']);
    assert.deepEqual(navigated, ['/chat/chatRoom?roomId=room-1&joinedOnly=true', '/board/view?id=12',
        '/follow/follower', '/comment?id=12&commentId=34', '/comment?id=12&commentId=34&replyId=56',
        '/account/transactions?account=9191000', '/admin/operations']);
});

test('a post initializes reactions and leaves the page only after successful deletion', async () => {
    const {context, replaced, navigated} = environment();
    const {bindPost} = require('../../main/resources/static/js/board/view.mjs');
    const {TemplateElement} = require('./template-fixture.cjs');
    const fields = Object.fromEntries(['delete', 'edit', 'addPhotos', 'complete', 'visibilitySaveButton', 'visibilityCancelButton']
        .map(id => [id, new TemplateElement('button')]));
    fields.detailReaction = {dataset: {id: '42', mine: '👍', author: '8'}, replaceWith(control) { this.control = control; }};
    context.document.getElementById = id => fields[id] || null;
    context.document.createElement = tag => new TemplateElement(tag);
    context.confirm = () => true;
    loadCommon(context);
    bindPost(context);
    assert.equal(fields.detailReaction.control.querySelector('#like42').dataset.reaction, '👍');

    context.fetch = async () => ({ok: false, json: async () => ({result: -404})});
    await fields.delete.onclick();
    assert.deepEqual(replaced, []);
    assert.deepEqual(navigated, []);

    context.fetch = async (path, request) => {
        assert.equal(path, '/api/board/view/delete?id=42');
        assert.equal(request.method, 'DELETE');
        return {ok: true, json: async () => ({result: 1, email: 'owner+tag@example.test'})};
    };
    await fields.delete.onclick();
    assert.deepEqual(replaced, ['/member/detail?email=owner%2Btag%40example.test']);
    assert.deepEqual(navigated, []);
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

test('leaving a profile closes its menu and clears the expanded state', () => {
    const {context, events} = environment();
    const actions = control(), toggle = control();
    context.document.querySelector = name => ({'.profileActions': actions, '.profileMenuToggle': toggle})[name] || control();
    const {bindProfileMenu} = require('../../main/resources/static/js/member/profile.mjs');
    bindProfileMenu({...context.window, document: context.document});
    toggle.listeners.click({stopPropagation() {}});
    assert.equal(actions.classList.contains('open'), true);
    events.pagehide({persisted: true});
    assert.equal(actions.classList.contains('open'), false);
    assert.equal(toggle.getAttribute('aria-expanded'), 'false');
});

test('leaving a board dismisses the share dialog unless a send is in progress', () => {
    const {context, events} = environment();
    const share = control(), close = control();
    share.close = () => { share.open = false; };
    context.document.getElementById = id => ({'board-share': share, 'board-share-close': close})[id] || control();
    vm.runInContext(source('core/client.js'), context);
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
    const settings = control(), toggle = control(), menu = control(), preferences = control(), back = control();
    const link = (href, more = false) => ({href, hasAttribute: name => more && name === 'data-nav-more'});
    const write = link('/board/write'), alerts = link('/notification/list'), memo = link('/memos', true);
    const extra = link('/search', true);
    const rail = settings.parentElement = {
        children: [write, link('/board/main'), extra, link('/chat/chatList'), alerts, memo, settings],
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
    assert.deepEqual(shortcuts.children, [memo, extra, preferences]);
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
    assert.deepEqual(shortcuts.children, [memo, extra, preferences]);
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
    for (const [item, expected] of [[profile, {visibility: 'PUBLIC'}], [call, {enabled: true}]]) {
        assert.equal(item.disabled, false);
        assert.equal(item.state.textContent, item.dataset.off);
        const before = writes;
        const saving = item.listeners.click({currentTarget: item});
        await item.listeners.click({currentTarget: item});
        assert.equal(writes, before + 1);
        assert.deepEqual(payload, expected);
        assert.equal(item.disabled, true);
        assert.equal(item.getAttribute('aria-checked'), 'false');
        complete({ok: true, json: async () => ({result: 1, ...expected})});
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
    vm.runInContext(source('core/client.js'), context);
    vm.runInContext(source('member/resend.js'), context);
    vm.runInContext(source('member/email_find.js'), context);
    await elements.get('find').listeners.click();
    assert.deepEqual(navigated, ['/member/updatePassword/member%40example.test']);
    assert.deepEqual(replaced, []);
    assert.equal(JSON.parse(stored.get('passwordRecoveryVerification')).token, 'verified-token');
});
