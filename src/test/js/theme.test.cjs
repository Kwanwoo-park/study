const {test} = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const {join} = require('node:path');
const vm = require('node:vm');
const theme = readFileSync(join(__dirname, '../../main/resources/static/js/common/theme.js'), 'utf8');

function loadTheme({saved, dark = false, memo = false, storageDisabled = false} = {}) {
    const writes = [];
    const control = theme => Object.assign(new EventTarget(), {
        dataset: {theme},
        classList: {toggle() {}},
        setAttribute(name, value) { this[name] = value; }
    });
    const choices = memo ? [] : ['system', 'light', 'dark'].map(control);
    const toggle = memo ? control() : null;
    const system = Object.assign(new EventTarget(), {matches: dark});
    const window = Object.assign(new EventTarget(), {matchMedia: () => system});
    const document = Object.assign(new EventTarget(), {
        readyState: 'loading',
        documentElement: {style: {}},
        body: {classList: {toggle(name, enabled) { this[name] = enabled; }}},
        querySelectorAll: () => choices,
        querySelector: selector => selector.startsWith('meta') ? null : toggle
    });
    vm.runInNewContext(theme, {
        document, window,
        localStorage: {
            getItem() {
                if (storageDisabled) throw new Error('storage disabled');
                return saved;
            },
            setItem(key, value) {
                if (storageDisabled) throw new Error('storage disabled');
                writes.push(value);
            },
        },
    });
    return {
        writes, toggle,
        isDark: () => document.body.classList['dark-mode'],
        appChange: detail => window.dispatchEvent(new CustomEvent('kwanwoo-theme', {detail})),
        ready: () => document.dispatchEvent(new Event('DOMContentLoaded')),
        systemChange(value) {
            system.matches = value;
            system.dispatchEvent(new Event('change'));
        },
        choice: value => choices.find(choice => choice.dataset.theme === value)
    };
}

test('the default theme follows live system changes without persisting a fixed mode', () => {
    const ui = loadTheme({dark: true});
    assert.equal(ui.isDark(), true);
    ui.ready();
    assert.equal(ui.choice('system')['aria-pressed'], 'true');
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
    assert.equal(ui.choice('light')['aria-pressed'], 'true');
    ui.choice('dark').dispatchEvent(new Event('click'));
    ui.systemChange(false);
    assert.equal(ui.isDark(), true);
    assert.equal(ui.choice('dark')['aria-pressed'], 'true');
    ui.choice('system').dispatchEvent(new Event('click'));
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
    assert.equal(ui.choice('dark')['aria-pressed'], 'true');
    ui.systemChange(false);
    ui.appChange('false');
    assert.equal(ui.isDark(), true);
    ui.appChange(false);
    assert.equal(ui.isDark(), false);
    assert.equal(ui.choice('light')['aria-pressed'], 'true');
    assert.deepEqual(ui.writes, []);
});

test('the memo toggle reflects the system theme and can set a manual mode', () => {
    const ui = loadTheme({memo: true});
    ui.ready();
    ui.systemChange(true);
    assert.equal(ui.toggle['aria-pressed'], 'true');
    ui.toggle.dispatchEvent(new Event('click'));
    assert.equal(ui.isDark(), false);
    assert.equal(ui.toggle['aria-pressed'], 'false');
    assert.deepEqual(ui.writes, ['light']);
});

test('theme selection still works on the page when browser storage is disabled', () => {
    const ui = loadTheme({dark: true, storageDisabled: true});
    ui.ready();
    assert.equal(ui.isDark(), true);
    ui.choice('light').dispatchEvent(new Event('click'));
    ui.systemChange(false);
    ui.systemChange(true);
    assert.equal(ui.isDark(), false);
});
