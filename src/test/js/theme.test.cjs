const {test} = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const {join} = require('node:path');
const vm = require('node:vm');
const resource = path => readFileSync(join(__dirname, '../../main/resources', path), 'utf8');
const theme = resource('static/js/common/theme.js');
const themeMeta = resource('templates/playground/rooftop.html').match(/<meta name="theme-color"[^>]*>/)[0];

function element() {
    const classes = new Set();
    const listeners = new Map();
    const attributes = new Map();
    return {
        classList: {
            contains: value => classes.has(value),
            toggle(value, active) {
                if (active) classes.add(value);
                else classes.delete(value);
            },
        },
        addEventListener: (name, listener) => listeners.set(name, listener),
        emit: (name, event) => listeners.get(name)(event),
        setAttribute: (name, value) => attributes.set(name, value),
        getAttribute: name => attributes.get(name),
    };
}

function loadTheme({saved, dark = false, memo = false, storageDisabled = false} = {}) {
    const body = element();
    const choices = memo ? [] : ['system', 'light', 'dark'].map(theme => ({...element(), dataset: {theme}}));
    const toggle = memo ? element() : null;
    const browserColor = {
        content: themeMeta.match(/content="([^"]+)"/)[1],
        dataset: {dark: themeMeta.match(/data-dark="([^"]+)"/)[1]},
    };
    const document = {
        ...element(),
        documentElement: {style: {}},
        body,
        readyState: 'loading',
        querySelectorAll: () => document.readyState === 'loading' ? [] : choices,
        querySelector(selector) {
            if (selector.startsWith('meta')) return browserColor;
            return document.readyState === 'loading' ? null : toggle;
        },
    };
    const system = {...element(), matches: dark};
    const window = element();
    const writes = [];
    vm.runInNewContext(theme, {
        document,
        window: {...window, matchMedia: query => {
            assert.equal(query, '(prefers-color-scheme: dark)');
            return system;
        }},
        localStorage: {
            getItem(key) {
                assert.equal(key, 'theme');
                if (storageDisabled) throw new Error('storage disabled');
                return saved;
            },
            setItem(key, value) {
                assert.equal(key, 'theme');
                if (storageDisabled) throw new Error('storage disabled');
                writes.push(value);
            },
        },
    });
    return {
        isDark: () => body.classList.contains('dark-mode'),
        appChange: detail => window.emit('kwanwoo-theme', {detail}),
        scheme: () => document.documentElement.style.colorScheme,
        browserColor,
        ready() {
            document.readyState = 'interactive';
            document.emit('DOMContentLoaded');
        },
        systemChange(dark) {
            system.matches = dark;
            system.emit('change');
        },
        choice: value => choices.find(choice => choice.dataset.theme === value),
        toggle,
        writes,
    };
}

test('the rooftop and main site share the dark page and panel colors', () => {
    function darkPalette(path) {
        const block = resource(path).match(/body\.dark-mode\s*\{([^}]+)\}/)[1];
        return Object.fromEntries([...block.matchAll(/--([\w-]+):\s*(#[\da-f]+)/gi)].map(([, key, value]) => [key, value]));
    }
    const site = darkPalette('static/css/common/common.css');
    const roof = darkPalette('static/css/playground/rooftop.css');
    assert.equal(site['page-bg'], '#12141d');
    assert.equal(site['surface-bg'], '#20232f');
    assert.equal(roof.ground, site['page-bg']);
    assert.equal(roof.paper, site['surface-bg']);
    assert.equal(loadTheme({saved: 'dark'}).browserColor.content, roof.ground);
});

test('the rooftop palette reaches the photo dialog outside the club and its buttons', () => {
    const css = resource('static/css/playground/rooftop.css');
    const studio = css.match(/^\.studio\s*\{([^}]+)\}/m)[1];
    const button = css.match(/^\.studio-btn\s*\{([^}]+)\}/m)[1];
    assert.match(studio, /--text-primary:\s*var\(--ink\)/);
    assert.match(studio, /--text-secondary:\s*var\(--muted\)/);
    assert.match(studio, /--border-color:\s*var\(--line\)/);
    assert.match(studio, /--surface-muted:\s*var\(--paper\)/);
    assert.match(button, /--surface-muted:\s*var\(--soft\)/);
});

test('the default theme follows live system changes without persisting a fixed mode', () => {
    const ui = loadTheme({dark: true});
    assert.equal(ui.isDark(), true);
    assert.equal(ui.scheme(), 'dark');
    assert.equal(ui.browserColor.content, '#12141d');
    ui.ready();
    assert.equal(ui.choice('system').getAttribute('aria-pressed'), 'true');
    ui.systemChange(false);
    assert.equal(ui.isDark(), false);
    assert.equal(ui.scheme(), 'light');
    assert.equal(ui.browserColor.content, '#f6f3e9');
    ui.systemChange(true);
    assert.equal(ui.isDark(), true);
    assert.deepEqual(ui.writes, []);
});

test('a saved manual mode overrides the system until system is selected', () => {
    const ui = loadTheme({saved: 'light', dark: true});
    ui.ready();
    assert.equal(ui.isDark(), false);
    assert.equal(ui.choice('light').getAttribute('aria-pressed'), 'true');
    ui.choice('dark').emit('click');
    ui.systemChange(false);
    assert.equal(ui.isDark(), true);
    assert.equal(ui.choice('dark').getAttribute('aria-pressed'), 'true');
    ui.choice('system').emit('click');
    assert.equal(ui.isDark(), false);
    ui.systemChange(true);
    assert.equal(ui.isDark(), true);
    assert.deepEqual(ui.writes, ['dark', 'system']);
});

test('embedded pages follow the app without overwriting the saved browser theme', () => {
    const ui = loadTheme({saved: 'light'});
    ui.appChange(true);
    ui.ready();
    assert.equal(ui.isDark(), true);
    assert.equal(ui.choice('dark').getAttribute('aria-pressed'), 'true');
    ui.systemChange(false);
    ui.appChange('false');
    assert.equal(ui.isDark(), true);
    ui.appChange(false);
    assert.equal(ui.isDark(), false);
    assert.equal(ui.choice('light').getAttribute('aria-pressed'), 'true');
    assert.deepEqual(ui.writes, []);
});

test('the memo toggle reflects the system theme and can set a manual mode', () => {
    const ui = loadTheme({memo: true});
    ui.ready();
    ui.systemChange(true);
    assert.equal(ui.toggle.getAttribute('aria-pressed'), 'true');
    ui.toggle.emit('click');
    assert.equal(ui.isDark(), false);
    assert.equal(ui.toggle.getAttribute('aria-pressed'), 'false');
    assert.deepEqual(ui.writes, ['light']);
});

test('theme selection still works on the page when browser storage is disabled', () => {
    const ui = loadTheme({dark: true, storageDisabled: true});
    ui.ready();
    assert.equal(ui.isDark(), true);
    ui.choice('light').emit('click');
    ui.systemChange(false);
    ui.systemChange(true);
    assert.equal(ui.isDark(), false);
});
