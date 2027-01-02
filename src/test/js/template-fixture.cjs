const {readFileSync} = require('node:fs');
const {join} = require('node:path');

// Only the simple selectors and static HTML used by the client-side templates.
const dataKey = name => name.slice(5).replace(/-([a-z])/g, (_, char) => char.toUpperCase());

class TemplateElement extends EventTarget {
    constructor(tag) {
        super();
        this.tagName = tag.toUpperCase();
        this.dataset = {};
        this.childNodes = [];
        this.classList = new Set();
        this.classList.contains = this.classList.has;
        this.classList.remove = this.classList.delete;
        this.classList.toggle = (name, on = !this.classList.has(name)) =>
            on ? this.classList.add(name) : this.classList.delete(name);
    }
    get className() { return [...this.classList].join(' '); }
    set className(value) {
        this.classList.clear();
        value.split(/\s+/).filter(Boolean).forEach(name => this.classList.add(name));
    }
    setAttribute(name, value) {
        if (name.startsWith('data-')) this.dataset[dataKey(name)] = String(value);
        else if (name === 'class') this.className = value;
        else this[name] = ['hidden', 'disabled'].includes(name) || String(value);
    }
    getAttribute(name) {
        const value = name.startsWith('data-') ? this.dataset[dataKey(name)] : this[name === 'class' ? 'className' : name];
        return value == null || value === false ? null : value === true ? '' : String(value);
    }
    removeAttribute(name) {
        if (name.startsWith('data-')) delete this.dataset[dataKey(name)];
        else delete this[name];
    }
    matches(selector) {
        if (selector.startsWith('.')) return this.classList.contains(selector.slice(1));
        if (selector.startsWith('#')) return this.id === selector.slice(1);
        const attr = selector.match(/^\[([\w-]+)(?:="([^"]*)")?\]$/);
        if (!attr) return this.tagName === selector.toUpperCase();
        const value = this.getAttribute(attr[1]);
        return attr[2] === undefined ? value !== null : value === attr[2];
    }
    querySelectorAll(selector) {
        return this.children.flatMap(child => [
            ...(child.matches(selector) ? [child] : []), ...child.querySelectorAll(selector)
        ]);
    }
    querySelector(selector) { return this.querySelectorAll(selector)[0] ?? null; }
    closest(selector) { return this.matches(selector) ? this : this.parentElement?.closest(selector) ?? null; }
    contains(node) { return node === this || this.children.some(child => child.contains(node)); }
    get children() { return this.childNodes.filter(node => typeof node === 'object'); }
    get firstElementChild() { return this.children[0] ?? null; }
    get textContent() { return this.childNodes.map(node => node.textContent ?? node).join(''); }
    set textContent(text) { this.replaceChildren(String(text)); }
    append(...nodes) {
        this.childNodes.push(...nodes);
        for (const node of nodes) if (typeof node === 'object') node.parentElement = this;
    }
    replaceChildren(...nodes) {
        for (const child of this.children) child.parentElement = null;
        this.childNodes = [];
        this.append(...nodes);
    }
    before(...nodes) { this.replaceWith(...nodes, this); }
    replaceWith(...nodes) {
        const parent = this.parentElement;
        if (parent) parent.replaceChildren(...parent.childNodes.flatMap(node => node === this ? nodes : [node]));
    }
    remove() { this.replaceWith(); }
}

function parse(html) {
    // A modal includes this input via the same server-side switch fragment as the detail page.
    html = html.replace(/<label th:replace="[^"]*visibilitySwitch\('modalEditVisibility'[^"]*"><\/label>/,
        '<label><input type="checkbox" id="modalEditVisibility"></label>');
    const root = new TemplateElement('fragment');
    const stack = [root];
    for (const token of html.match(/<[^>]+>|[^<]+/g)) {
        if (token.startsWith('</')) stack.pop();
        else if (!token.startsWith('<')) stack.at(-1).append(token);
        else if (!token.startsWith('<!')) {
            const [, tag, attrs] = token.match(/^<([\w-]+)([^>]*)>$/);
            const node = new TemplateElement(tag);
            for (const [, name, value] of attrs.matchAll(/([\w:-]+)(?:="([^"]*)")?/g)) {
                node.setAttribute(name, value ?? '');
            }
            stack.at(-1).append(node);
            if (!['img', 'input', 'br', 'hr', 'source'].includes(tag) && !token.endsWith('/>')) stack.push(node);
        }
    }
    if (root.children.length !== 1 || stack.length !== 1) throw Error('Expected a single template root');
    const node = root.firstElementChild;
    node.remove();
    return node;
}

function installTemplates(document) {
    const templates = new Map();
    const original = document.getElementById?.bind(document);
    const files = ['fragments/member-list', 'fragments/comment-modal', 'fragments/board-modal',
        'board/main', 'fragments/board-feed', 'comment/list'];
    for (const file of files) {
        const source = readFileSync(join(__dirname, '../../main/resources/templates', file + '.html'), 'utf8');
        for (const [, id, html] of source.matchAll(/<template\b[^>]*\bid="([^"]+)"[^>]*>([\s\S]*?)<\/template>/g)) {
            const firstElementChild = {cloneNode: () => parse(html)};
            templates.set(id, {content: {firstElementChild}});
        }
    }
    document.getElementById = id => templates.get(id) ?? original?.(id) ?? null;
}

// Keep both editor fixtures in the same script order as the shared Thymeleaf block.
function withEditorScripts(html) {
    const source = readFileSync(join(__dirname, '../../main/resources/templates/fragments/workspace.html'), 'utf8');
    const editor = source.match(/th:fragment="editorScripts">([\s\S]*?)<\/th:block>/)[1];
    return html.replace('<th:block th:replace="~{fragments/workspace :: editorScripts}"></th:block>', editor);
}

module.exports = {installTemplates, TemplateElement, withEditorScripts};
