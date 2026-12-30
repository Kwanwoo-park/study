(() => {
    'use strict';

    const names = {text: '텍스트', title: '제목', check: '체크리스트', code: '코드', quote: '인용문'};
    const fence = '```';
    const due = / @(\+\d{1,4}|\d{4}-\d{2}-\d{2})$/;

    // Keep the original markup (including code language and indentation) around the editable text.
    function read(block) {
        const {kind, raw} = block;
        if (!names[kind]) return null;
        let prefix = '', suffix = '';
        if (kind === 'title') prefix = raw.slice(0, raw.indexOf(' ') + 1);
        if (kind === 'quote') prefix = '> ';
        if (kind === 'check') {
            prefix = /^\s*- \[[ xX]\]\s/.exec(raw)[0];
            suffix = due.exec(raw.slice(prefix.length))?.[0] || '';
        }
        if (kind === 'code') {
            prefix = raw.slice(0, raw.indexOf('\n') + 1);
            suffix = raw.slice(raw.lastIndexOf('\n'));
            if (!prefix || !suffix.trimStart().startsWith(fence)) return null;
            return {prefix, text: block.text, suffix};
        }
        return {prefix, text: raw.slice(prefix.length, raw.length - suffix.length), suffix};
    }

    function serialize({prefix, suffix}, value) {
        if (prefix.trimStart().startsWith(fence)) return window.StudyBlocks.serializeCode(prefix, value, suffix);
        return prefix + value + suffix;
    }

    function format(name, text, done = false) {
        const check = done ? '- [x] ' : '- [ ] ';
        switch (name) {
            case '제목': return '# ' + text;
            case '제목 2': return '## ' + text;
            case '제목 3': return '### ' + text;
            case '인용문': return '> ' + text;
            case '코드': return window.StudyBlocks.serializeCode(fence + '\n', text, '\n' + fence);
            case '체크리스트': return check + text;
            case '할 일': return check + text + ' @+0';
            case '일정': return check + text + ' @' + new Date(Date.now() + 32400000).toISOString().slice(0, 10);
            default: return text;
        }
    }

    function deadline(parts, change) {
        const {el} = window.Study;
        const relative = parts.suffix.startsWith(' @+');
        const original = () => parts.suffix.slice(relative ? 3 : 2);
        const field = el('input', relative
            ? {type: 'number', min: 0, max: 9999, title: '템플릿 복제 시작일부터 며칠 뒤에 마감할지 정해요.', 'aria-label': '시작일로부터 며칠 뒤'}
            : {type: 'date', min: '1000-01-01', max: '9999-12-31', title: '템플릿 복제 시 적용할 마감일', 'aria-label': '마감일'});
        field.value = original();
        field.addEventListener('keydown', event => {
            if (event.key === 'Enter') {
                event.preventDefault();
                field.blur();
            }
        });
        function update() {
            if (!field.validity.valid || !field.value) return;
            const value = relative ? '+' + field.valueAsNumber : field.value;
            if (!change(parts.prefix, ' @' + value)) field.value = original();
        }
        field.addEventListener('input', update);
        field.addEventListener('change', () => {
            update();
            field.value = original();
        });
        return el('label', {class: 'memo-block-due'}, relative && '시작일 +', field, relative && '일');
    }

    function type({kind, parts}) {
        if (kind === 'title' && parts.prefix.length > 2) return '제목 ' + (parts.prefix.length - 1);
        if (kind === 'check' && parts.suffix) return parts.suffix.startsWith(' @+') ? '할 일' : '일정';
        return names[kind];
    }

    function build(block, actions) {
        const {el} = window.Study;
        const {parts, kind} = block;
        const label = type(block);
        const placeholder = kind === 'text' ? '내용을 입력하거나 / 로 블록 추가' : label + ' 입력';
        const field = el('textarea', {rows: 1, 'data-kind': kind, 'aria-label': label, spellcheck: 'false', placeholder});
        field.value = parts.text;
        const wrapper = el('div', {class: 'memo-block-text'});
        if (kind === 'title') wrapper.dataset.level = parts.prefix.length - 1;

        function change(prefix, suffix) {
            if (!actions.commit(prefix + parts.text + suffix, true)) return false;
            Object.assign(parts, {prefix, suffix});
            return true;
        }

        if (kind === 'check') {
            const box = el('input', {type: 'checkbox', checked: block.done, 'aria-label': label + ' 완료'});
            box.addEventListener('change', () => {
                const prefix = parts.prefix.replace(/\[[ xX]\]/, box.checked ? '[x]' : '[ ]');
                if (change(prefix, parts.suffix)) block.done = box.checked;
                else box.checked = block.done;
            });
            wrapper.append(box);
        }
        wrapper.append(field);
        if (kind === 'check' && parts.suffix) wrapper.append(deadline(parts, change));

        function continuation() {
            return kind === 'check' ? parts.prefix.replace(/\[[xX]\]/, '[ ]') : '';
        }

        function split() {
            const left = field.value.slice(0, field.selectionStart);
            const right = field.value.slice(field.selectionEnd);
            if (kind === 'text' && left === fence && !right) return actions.replace([format('코드', '')], 0);
            if (kind === 'check' && !field.value) return actions.replace([''], 0);
            const next = continuation() + right + parts.suffix;
            actions.replace([parts.prefix + left + parts.suffix, next], 1);
        }

        field.addEventListener('beforeinput', event => {
            if (event.defaultPrevented || event.isComposing || !event.cancelable || kind === 'code') return;
            if (event.inputType === 'insertLineBreak' || event.inputType === 'insertParagraph') {
                event.preventDefault();
                split();
            } else if (event.inputType === 'insertText' && event.data === '/' && !field.value && kind === 'text') {
                event.preventDefault();
                actions.insert();
            }
        });
        field.addEventListener('keydown', event => {
            if (event.isComposing || event.keyCode === 229 || event.defaultPrevented) return;
            if (event.key === 'Enter' && (event.ctrlKey || event.metaKey)) {
                event.preventDefault();
                actions.replace([block.raw, ''], 1);
                return;
            }
            if (field.selectionStart !== field.selectionEnd || event.shiftKey || event.ctrlKey || event.metaKey || event.altKey) return;
            const start = field.selectionStart === 0, end = field.selectionEnd === field.value.length;
            if (start && event.key === 'Backspace' && kind !== 'code') {
                event.preventDefault();
                if (kind === 'text') actions.merge();
                else actions.replace([field.value], 0);
            } else if ((start && ['ArrowUp', 'ArrowLeft'].includes(event.key)) ||
                       (end && ['ArrowDown', 'ArrowRight'].includes(event.key))) {
                if (actions.step(event.key === 'ArrowUp' || event.key === 'ArrowLeft' ? -1 : 1)) event.preventDefault();
            }
        });
        field.addEventListener('input', event => {
            const raw = serialize(parts, field.value);
            // A paste may introduce multiple blocks. Never replace a control during Korean composition.
            if (!event.isComposing && ((kind !== 'code' && field.value.includes('\n')) ||
                (kind === 'text' && (event.inputType === 'insertFromPaste' || /^(?:#{1,3} |> |- \[[ xX]\] )$/.test(raw))))) {
                const separator = parts.suffix + '\n' + continuation();
                const expand = value => parts.prefix + value.replaceAll('\n', separator);
                const offset = expand(field.value.slice(0, field.selectionStart)).length;
                if (!actions.paste(expand(field.value) + parts.suffix, offset)) field.value = parts.text;
            } else if (actions.commit(raw, false)) {
                parts.text = field.value;
                actions.resize(field);
            } else field.value = parts.text;
        });
        function sourceOffset(position) {
            if (kind !== 'code') return parts.prefix.length + position;
            const start = block.raw.indexOf('\n') + 1;
            let offset = start + position;
            if (block.raw.length > start + parts.text.length + parts.suffix.length) {
                // Each escaped fence adds a backslash before the visible code.
                for (const match of parts.text.matchAll(/^([^\S\n]*)\\*```/gm)) {
                    if (match.index + match[1].length >= position) break;
                    offset++;
                }
            }
            return offset;
        }
        for (const event of ['focus', 'select', 'keyup', 'mouseup', 'blur']) {
            field.addEventListener(event, () => actions.select(sourceOffset(field.selectionStart), sourceOffset(field.selectionEnd)));
        }
        return wrapper;
    }

    window.MemoBlockText = {read, type, format, serialize, build};
})();
