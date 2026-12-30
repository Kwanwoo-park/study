const {readFileSync} = require('node:fs');
const {join} = require('node:path');
const vm = require('node:vm');

const read = file => readFileSync(join(__dirname, '../../main/resources', file), 'utf8');
const tick = () => new Promise(setImmediate);

function run(globals, ...scripts) {
    const context = vm.createContext(globals);
    for (const name of scripts) {
        const filename = 'static/js/' + name + '.js';
        vm.runInContext(read(filename), context, {filename});
    }
    return context;
}

function setupOperations(globals) {
    globals.window = globals;
    return run(globals, 'core/client', 'core/ui', 'studio/kit');
}

// Only the DOM operations exercised by the admin pages. Never interpret response data as HTML.
class Element {
    children = [];
    listeners = {};
    attributes = {};
    dataset = {};
    classList = {add() {}, remove() {}, toggle() {}};
    get value() { return this.attributes.value ?? ''; }
    set value(value) { this.setAttribute('value', value); }
    disabled = false;
    isConnected = true;
    text = '';
    set innerHTML(_) { throw new Error('Render untrusted data as text'); }
    set textContent(value) { this.replaceChildren(); this.text = String(value); }
    get textContent() { return this.text + this.children.map(child => child.textContent ?? child).join(''); }
    append(...nodes) { this.children.push(...nodes); }
    prepend(...nodes) { this.children.unshift(...nodes); }
    replaceChildren(...nodes) { this.text = ''; this.children = nodes; }
    setAttribute(key, value) { this.attributes[key] = String(value); }
    getAttribute(key) { return this.attributes[key]; }
    removeAttribute(key) { delete this.attributes[key]; }
    addEventListener(type, fn) { this.listeners[type] = fn; }
    trigger(type, event = {}) { return this.listeners[type](event); }
    click() { return this.trigger('click'); }
    focus() { this.focused = true; }
}

function templateElements(page, prefix) {
    const html = read('templates/admin/' + page + '.html');
    // Shared controls declare their element IDs as named Thymeleaf arguments.
    const ids = new RegExp(`\\b(?:id|autoId|buttonId)\\s*=\\s*["']${prefix}-([^"']+)["']`, 'g');
    return Object.fromEntries([...html.matchAll(ids)].map(match => [match[1], new Element()]));
}

module.exports = {Element, run, setupOperations, templateElements, tick};
