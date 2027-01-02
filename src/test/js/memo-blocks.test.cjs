const {test} = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const {join} = require('node:path');
const vm = require('node:vm');
const {withEditorScripts} = require('./template-fixture.cjs');

class Element extends EventTarget {
    children = [];
    classList = {add() {}};
    dataset = {};
    style = {};
    value = '';
    isConnected = true;
    constructor(tag) { super(); this.tag = tag; }
    setAttribute(key, value) { this[key] = String(value); }
    append(...nodes) { this.children.push(...nodes); }
    replaceChildren(...nodes) { this.children = nodes; }
    before(node) { this.toolbar = node; }
    after(node) { this.editor = node; }
    showModal() { this.open = true; }
    close() { this.open = false; }
    setRangeText(value, start, end) { this.value = this.value.slice(0, start) + value + this.value.slice(end); }
    setSelectionRange(start, end) { this.selectionStart = start; this.selectionEnd = end; }
    focus() { this.dispatchEvent(new Event('focus')); }
    contains() { return false; }
    all() { return [this, ...this.children.flatMap(n => n instanceof Element ? n.all() : [])]; }
    querySelector(selector) { return this.all().find(n => selector.startsWith(n.tag)); }
}

function open(value, studio = false) {
    const source = Object.assign(new Element('textarea'), {value, maxLength: 20000, id: studio ? '' : 'memo-content'});
    const document = {
        body: new Element('body'),
        createElement: tag => new Element(tag),
        getElementById: id => id === source.id ? source : null,
        querySelector: () => null
    };
    const page = vm.createContext({document, Event, requestAnimationFrame() {}, setTimeout() {},
        ResizeObserver: class { observe() {} }});
    page.window = page;
    const view = studio ? 'studio/index.html' : 'memo/memos.html';
    const template = withEditorScripts(readFileSync(join(__dirname, '../../main/resources/templates', view), 'utf8'));
    const scripts = template.matchAll(/src="\/js\/(studio\/kit|memo\/block-[\w-]+|common\/blocks)\.js/g);
    for (const file of ['core/ui', ...Array.from(scripts, match => match[1])]) {
        vm.runInContext(readFileSync(join(__dirname, '../../main/resources/static/js', file + '.js'), 'utf8'), page);
    }
    if (studio) {
        const wrapper = page.StudyBlocks.memoEditor(source);
        [source.toolbar, , source.editor] = wrapper.children;
    }
    const saved = [];
    source.addEventListener('input', () => saved.push(source.value));
    const field = label => source.editor.all().find(node => node['aria-label'] === label);
    const button = name => source.toolbar.all().find(node => node.children[0] === name);
    const choose = name => document.body.children.at(-1).all().find(node => node.children[0] === name).onclick(new Event('click'));
    return {source, saved, field, button, choose, blocks: page.StudyBlocks};
}

function edit(field, value) {
    field.value = value;
    field.setSelectionRange(value.length, value.length);
    field.dispatchEvent(new Event('input'));
}

test('studio memo dialogs mount interactive fields without personal memo export buttons', () => {
    const {source, saved, field, button} = open('- [ ] 준비\n| 이름 | 설명 |', true);
    assert.equal(source.hidden, true);
    assert.equal(button('선택 → 게시글'), undefined);
    const checkbox = field('체크리스트 완료');
    checkbox.checked = true;
    checkbox.dispatchEvent(new Event('change'));
    edit(field('1행 2열'), '비고');
    assert.equal(saved.at(-1), '- [x] 준비\n| 이름 | 비고 |');
});

test('inserting from source mode creates a usable block without storing sample text', async () => {
    const {source, field, button, choose} = open('본문');
    await button('원문 편집').onclick(new Event('click'));
    source.setSelectionRange(2, 2);
    await button('＋ 블록').onclick(new Event('click'));
    await choose('체크리스트');
    assert.equal(source.hidden, true);
    assert.equal(source.value, '본문\n- [ ] ');
    edit(field('체크리스트'), '테스트');
    assert.equal(source.value, '본문\n- [ ] 테스트');
});

test('inline edits update the original memo and undo without applying a preview or altering untouched markup', () => {
    const original = '## 제목\n  - [X] 내용 @+4\n```js\n- [ ] 예제\n```';
    const {source, saved, field, button, blocks} = open(original);
    assert.equal(source.hidden, true);
    assert.deepEqual(saved, []);
    assert.equal(field('코드').value, '- [ ] 예제');
    assert.equal(field('할 일').value, '내용');
    const checkbox = field('할 일 완료');
    checkbox.checked = false;
    checkbox.dispatchEvent(new Event('change'));
    assert.deepEqual(saved, [original.replace('[X]', '[ ]')]);
    edit(field('제목 2'), '기록');
    assert.equal(source.value, saved[0].replace('제목', '기록'));
    button('실행 취소').onclick();
    assert.equal(field('제목 2').value, '제목');
    button('다시 실행').onclick();
    assert.equal(field('제목 2').value, '기록');
    source.value = '다른 메모';
    blocks.resetHistory(source);
    assert.equal(button('실행 취소').disabled, true);
    assert.equal(field('텍스트').value, '다른 메모');
    checkbox.dispatchEvent(new Event('change'));
    assert.equal(source.value, '다른 메모');
});

test('pasting in a schedule preserves deadlines and new lines become unchecked tasks', () => {
    const {source, field} = open('- [x] 준비 @2027-01-02');
    edit(field('일정'), '수정\n검토');
    assert.equal(source.value, '- [x] 수정 @2027-01-02\n- [ ] 검토 @2027-01-02');
    const date = field('마감일');
    date.validity = {valid: true};
    edit(date, '2027-01-04');
    assert.equal(source.value, '- [x] 수정 @2027-01-04\n- [ ] 검토 @2027-01-02');
});

test('table cells round-trip pipes and preserve alignment, with no partial saves at the memo limit', () => {
    const {source, saved, field, blocks} = open('| 이름 | 설명 |\n| :--- | ---: |\n| A | B |');
    edit(field('2행 1열'), '하나|둘 & 셋');
    assert.equal(source.value, '| 이름 | 설명 |\n| :--- | ---: |\n| 하나&#124;둘 &amp; 셋 | B |');
    blocks.resetHistory(source);
    assert.equal(field('2행 1열').value, '하나|둘 & 셋');
    edit(field('2행 1열'), 'a'.repeat(20000));
    assert.equal(field('2행 1열').value, '하나|둘 & 셋');
    assert.deepEqual(saved, [source.value]);
});

test('code containing Markdown fences and literal backslashes remains one code block after reopening', () => {
    const original = '```md\n\\```example\n```\n- [ ] 실제 할 일';
    const {source, field, blocks} = open(original);
    assert.equal(field('코드').value, '\\```example');
    const example = '  ```js\n- [ ] 예시\n  ```\n\\```example\n마지막 줄';
    edit(field('코드'), example);
    assert.equal(source.value.split('\n').filter(line => line.trimStart().startsWith('```')).length, 2);
    const preview = blocks.parse(source.value);
    assert.equal(preview.length, 2);
    assert.equal(preview[0].text, example);
    assert.equal(preview[1].text, '실제 할 일');
    blocks.resetHistory(source);
    const code = field('코드');
    assert.equal(code.value, example);
    code.setSelectionRange(example.indexOf('마지막'), example.length);
    code.dispatchEvent(new Event('select'));
    assert.equal(source.value.slice(source.selectionStart, source.selectionEnd), '마지막 줄');
    edit(code, '\\```example');
    assert.equal(source.value, original);
});

test('an unfinished fence leaves later memo fields editable and preserves the existing preview', () => {
    const original = '```js\n# 제목\n- [ ] 준비';
    const {source, saved, field, blocks} = open(original);
    assert.equal(field('텍스트').value, '```js');
    assert.equal(field('제목').value, '제목');
    assert.equal(field('체크리스트').value, '준비');
    assert.equal(source.value, original);
    assert.deepEqual(saved, []);
    assert.equal(blocks.parse(original)[0].text, '# 제목\n- [ ] 준비');
});
