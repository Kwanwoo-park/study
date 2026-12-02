const {test} = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const {join} = require('node:path');
const vm = require('node:vm');
const theme = readFileSync(join(__dirname, '../../main/resources/static/js/common/theme.js'), 'utf8');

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
        emit: name => listeners.get(name)(),
        setAttribute: (name, value) => attributes.set(name, value),
        getAttribute: name => attributes.get(name),
    };
}

function loadTheme({saved, dark = false, memo = false, storageDisabled = false} = {}) {
    const body = element();
    const choices = memo ? [] : ['system', 'light', 'dark'].map(theme => ({...element(), dataset: {theme}}));
    const toggle = memo ? element() : null;
    const document = {
        ...element(),
        body,
        readyState: 'loading',
        querySelectorAll: () => document.readyState === 'loading' ? [] : choices,
        querySelector: () => document.readyState === 'loading' ? null : toggle,
    };
    const system = {...element(), matches: dark};
    const writes = [];
    vm.runInNewContext(theme, {
        document,
        window: {matchMedia: query => {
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

test('the default theme follows live system changes without persisting a fixed mode', () => {
    const ui = loadTheme({dark: true});
    assert.equal(ui.isDark(), true);
    ui.ready();
    assert.equal(ui.choice('system').getAttribute('aria-pressed'), 'true');
    ui.systemChange(false);
    assert.equal(ui.isDark(), false);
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
