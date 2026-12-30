(() => {
    'use strict';

    const editableTypes = ['텍스트', '제목', '제목 2', '제목 3', '체크리스트', '할 일', '일정', '인용문', '코드'];

    function picker(title, types, choose) {
        const {el, dialog, field, button} = window.Study;
        const query = field('블록 검색', {type: 'search'});
        const choices = types.map(type => button(type, () => {
            menu.close();
            choose(type);
        }));
        const menu = dialog(title, query, el('div', {class: 'memo-block-options'}, choices));
        query.addEventListener('input', () => {
            for (const choice of choices) choice.hidden = !choice.textContent.includes(query.value.trim());
        });
        query.addEventListener('keydown', event => {
            if (event.isComposing || event.keyCode === 229) return;
            const first = choices.find(choice => !choice.hidden);
            if (event.key === 'Enter') first?.click();
            if (event.key === 'ArrowDown') first?.focus();
        });
        query.focus();
    }

    function mount(input, {history, parse, draw, commands, attach, previewButton, change}) {
        const {el, button, row, dialog, notify} = window.Study;
        const text = window.MemoBlockText, table = window.MemoBlockTable;
        const root = el('fieldset', {id: input.id === 'memo-content' ? 'memo-blocks' : null,
            class: 'memo-blocks', 'aria-label': '메모 블록 편집'});
        const list = el('div', {class: 'memo-block-list'});
        const add = el('button', {type: 'button', class: 'memo-block-add', onclick: () => insert(blocks.length - 1, 'end')}, '＋ 블록 추가');
        const toggle = button('원문 편집', () => {
            if (input.disabled || input.readOnly) return;
            if (root.hidden) render();
            else sourceMode();
            if (root.hidden) input.focus();
            else focus(current);
        });
        root.append(list, add);
        let blocks = [], source, current = 0, dragging;
        const active = () => !root.hidden;

        function sourceMode(message) {
            input.hidden = previewButton.hidden = false;
            root.hidden = true;
            toggle.textContent = '블록 편집';
            list.replaceChildren();
            if (message) notify(message);
        }

        function resize(field) {
            field.style.height = 'auto';
            field.style.height = field.scrollHeight + 'px';
        }

        function fit() {
            const fields = [...list.querySelectorAll('textarea')];
            for (const field of fields) field.style.height = 'auto';
            const heights = fields.map(field => field.scrollHeight);
            fields.forEach((field, i) => field.style.height = heights[i] + 'px');
        }

        function render() {
            // Keep only the pictures the reader already opened in this memo.
            const pictures = new Map();
            for (const block of blocks) {
                if (block.picture?.querySelector('img')) pictures.set(block.raw, block.picture);
            }
            source = input.value;
            blocks = parse(source);
            if (blocks.length > 500 || blocks.some(b => b.kind === 'table' && !table.canEdit(b.raw))) {
                return sourceMode('블록 500개 또는 표 한 개당 1,000칸을 넘으면 원문으로 편집할 수 있어요.');
            }
            for (const block of blocks) {
                if (pictures.has(block.raw)) {
                    block.picture = pictures.get(block.raw);
                    pictures.delete(block.raw);
                }
                // Older insert menus saved an empty URL marker. Offer a real address field for it.
                if (block.kind === 'text' && /^!?\[[^\]]*\]\(https?:\/\/\)$/i.test(block.raw)) {
                    block.kind = block.raw.startsWith('!') ? 'image' : 'link';
                    block.url = '';
                }
                block.parts = text.read(block);
                if (block.kind === 'code' && !block.parts) return sourceMode('코드의 닫는 기호를 원문에 추가하면 블록으로 편집할 수 있어요.');
            }
            current = Math.min(current, blocks.length - 1);
            dragging = null;
            input.hidden = previewButton.hidden = true;
            root.hidden = false;
            toggle.textContent = '원문 편집';
            list.replaceChildren(...blocks.map(entry));
            requestAnimationFrame(fit);
        }

        function focus(index, caret) {
            const node = list.children[index];
            if (!node) return false;
            const target = node.querySelector('textarea, input[type="text"], a') || node.querySelector('button');
            target.focus();
            if (target.setSelectionRange) {
                const at = caret ?? target.value.length;
                target.setSelectionRange(at, at);
            }
            return true;
        }

        // The same textarea owns revisions, drafts, selection exports and undo in both editing modes.
        function write(value, structural) {
            if (!active() || source !== input.value || input.disabled || input.readOnly || !input.isConnected) return false;
            if (value.length > input.maxLength) {
                notify('메모는 20,000자까지 입력할 수 있어요.');
                return false;
            }
            if (source === value) return true;
            input.value = source = value;
            if (structural) history.record(false);
            input.dispatchEvent(new Event('input', {bubbles: true}));
            return true;
        }

        function commit(index, block, raw, structural) {
            if (blocks[index] !== block) return false;
            if (!write(blocks.map(b => b === block ? raw : b.raw).join('\n'), structural)) return false;
            block.raw = raw;
            return true;
        }

        function replace(index, count, values, target = index, caret) {
            const lines = blocks.map(block => block.raw);
            lines.splice(index, count, ...values);
            // Adjacent pipe rows are one table in the shared text format.
            for (let i = lines.length - 1; i > 0; i--) {
                if (/^\|.*\|$/s.test(lines[i - 1]) && /^\|.*\|$/s.test(lines[i])) {
                    lines.splice(i, 0, '');
                    if (i <= target) target++;
                }
            }
            if (!write(lines.join('\n'), true)) return false;
            current = Math.min(target, Math.max(0, lines.length - 1));
            render();
            if (active()) {
                // Link and attachment dialogs finish closing after their successful commit.
                if (document.querySelector('dialog[open]')) requestAnimationFrame(() => focus(current, caret));
                else focus(current, caret);
            } else input.focus();
            return true;
        }

        function chooseBlock(selected, insertAt, direct) {
            function choose(name) {
                const link = name === '이미지' || name === '링크';
                const useSelection = !!selected && (editableTypes.includes(name) || (link && !selected.includes('\n')));
                const apply = raw => insertAt(raw, useSelection);
                if (name === '표') return apply(table.initial);
                if (name === '구분선') return apply('---');
                if (link) return window.MemoBlockLink.edit(name === '이미지', useSelection ? selected : '', '', apply);
                if (editableTypes.includes(name)) {
                    const lines = name === '코드' ? [selected] : selected.split('\n');
                    return apply(lines.map(line => text.format(name, line)).join('\n'));
                }
                attach(name, apply);
            }
            if (direct) return choose(direct);
            const types = commands.flatMap(name => name === '제목' ? [name, '제목 2', '제목 3'] : name);
            picker('블록 추가', types, choose);
        }

        function insert(index = current, position = 'cursor') {
            const block = blocks[index];
            const field = list.children[index]?.querySelector('textarea');
            const pick = position === 'cursor' && block.kind === 'text' && field;
            const selected = pick ? field.value.slice(field.selectionStart, field.selectionEnd) : '';
            chooseBlock(selected, (raw, useSelection) => {
                if (blocks[index] !== block) return false;
                const before = useSelection && field.selectionStart ? [field.value.slice(0, field.selectionStart)] : [];
                const after = useSelection && field.selectionEnd < field.value.length ? [field.value.slice(field.selectionEnd)] : [];
                const reuse = useSelection || (position !== 'below' && block.raw === '');
                const start = reuse ? index : index + 1;
                return replace(start, reuse ? 1 : 0, [...before, raw, ...after], start + before.length);
            });
        }

        function insertFromSource(name, slashStart) {
            const {value, selectionStart, selectionEnd} = input;
            const selected = slashStart == null ? value.slice(selectionStart, selectionEnd) : '';
            chooseBlock(selected, (raw, useSelection) => {
                if (active() || input.value !== value) throw Error('본문이 변경됐어요. 다시 열어 주세요.');
                const start = slashStart ?? (useSelection ? selectionStart : selectionEnd);
                const prefix = start && value[start - 1] !== '\n' ? '\n' : '';
                const suffix = selectionEnd < value.length && value[selectionEnd] !== '\n' ? '\n' : '';
                change(start, selectionEnd, prefix + raw + suffix);
                render();
                if (active()) {
                    let offset = start + prefix.length;
                    current = 0;
                    while (current < blocks.length - 1 && offset > blocks[current].raw.length) {
                        offset -= blocks[current++].raw.length + 1;
                    }
                    requestAnimationFrame(() => focus(current));
                }
                return true;
            }, name);
        }

        function move(from, to) {
            if (from === to || to < 0 || to >= blocks.length) return;
            const lines = blocks.map(block => block.raw);
            lines.splice(to, 0, ...lines.splice(from, 1));
            replace(0, blocks.length, lines, to);
        }

        function menu(block, index) {
            const action = (name, fn, style) => button(name, () => {
                options.close();
                if (blocks[index] === block) fn();
            }, style);
            const options = dialog('블록 메뉴', row(
                action('아래에 추가', () => insert(index, 'below')),
                block.parts && action('유형 변경', () => picker('유형 변경', editableTypes.filter(t => t !== text.type(block)), name => {
                    if (blocks[index] !== block) return;
                    const value = block.parts.text;
                    const lines = name === '코드' ? [value] : value.split('\n');
                    replace(index, 1, lines.map(line => text.format(name, line, block.done)));
                })),
                action('복제', () => replace(index, 0, [block.raw], index + 1)),
                index > 0 && action('위로', () => move(index, index - 1)),
                index < blocks.length - 1 && action('아래로', () => move(index, index + 1)),
                action('삭제', () => replace(index, 1, []), 'danger')
            ));
        }

        function textActions(block, index) {
            return {
                resize,
                commit: (raw, structural) => commit(index, block, raw, structural),
                insert: () => insert(index),
                replace: (values, target) => replace(index, 1, values, index + target, 0),
                step: direction => focus(index + direction, direction > 0 ? 0 : undefined),
                select(start, end) {
                    if (!active() || blocks[index] !== block) return;
                    let offset = 0;
                    for (let i = 0; i < index; i++) offset += blocks[i].raw.length + 1;
                    input.setSelectionRange(offset + start, offset + end);
                },
                merge() {
                    if (!index) return;
                    const previous = blocks[index - 1].parts;
                    if (!block.raw) return replace(index, 1, [], index - 1);
                    if (!previous) return focus(index - 1);
                    const joined = text.serialize(previous, previous.text + block.raw);
                    replace(index - 1, 2, [joined], index - 1, previous.text.length);
                },
                paste(raw, offset) {
                    const pasted = parse(raw);
                    let line = 0;
                    while (line < pasted.length - 1 && offset > pasted[line].raw.length) {
                        offset -= pasted[line++].raw.length + 1;
                    }
                    const prefix = text.read(pasted[line])?.prefix || '';
                    return replace(index, 1, pasted.map(b => b.raw), index + line, Math.max(0, offset - prefix.length));
                }
            };
        }

        function content(block, index) {
            if (block.parts) return text.build(block, textActions(block, index));
            if (block.kind === 'table') return table.build(block.raw, (raw, structural) => commit(index, block, raw, structural));
            if (block.kind === 'rule') return draw(block);
            const image = block.kind === 'image';
            const edit = !block.url.startsWith('/') && button(block.url ? '수정' : '주소 입력', () => {
                const label = block.raw.slice(block.raw.indexOf('[') + 1, block.raw.indexOf(']'));
                window.MemoBlockLink.edit(image, label, block.url,
                    raw => blocks[index] === block && replace(index, 1, [raw]));
            });
            if (!block.url) return el('div', {class: 'memo-block-link'}, image ? '이미지' : '링크', edit);
            if (image && block.url.startsWith('https://')) {
                block.picture ??= el('div', {class: 'memo-block-picture'}, draw(block));
                return el('div', {class: 'memo-block-link'}, block.picture, edit);
            }
            const item = draw(block);
            item.setAttribute('data-memo-navigation', '');
            return el('div', {class: 'memo-block-link'}, item, edit);
        }

        function entry(block, index) {
            const title = '블록 메뉴 · 드래그하여 이동';
            const plus = el('button', {type: 'button', class: 'memo-block-plus', title: '아래에 블록 추가',
                'aria-label': (index + 1) + '번째 블록 아래에 추가', onclick: () => insert(index, 'below')}, '＋');
            const handle = el('button', {type: 'button', class: 'memo-block-handle', title,
                draggable: 'true', 'aria-label': (index + 1) + '번째 블록 메뉴', onclick: () => menu(block, index)}, '⠿');
            const node = el('div', {class: 'memo-block', 'data-kind': block.kind}, handle, content(block, index), plus);
            node.addEventListener('focusin', event => {
                current = index;
                if (event.target.tagName !== 'TEXTAREA') input.setSelectionRange(0, 0);
            });
            handle.ondragstart = event => {
                dragging = index;
                event.dataTransfer.effectAllowed = 'move';
                event.dataTransfer.setData('text/plain', String(index));
            };
            handle.ondragend = () => { dragging = null; };
            node.ondragover = event => {
                if (dragging == null) return;
                event.preventDefault();
                node.classList.add('is-target');
            };
            node.ondragleave = () => node.classList.remove('is-target');
            node.ondrop = event => {
                if (dragging == null) return;
                event.preventDefault();
                node.classList.remove('is-target');
                move(dragging, index);
                dragging = null;
            };
            return node;
        }

        root.addEventListener('keydown', history.shortcut);
        root.addEventListener('beforeinput', history.beforeInput);
        input.addEventListener('input', () => {
            if (!active() || source === input.value) return;
            const editing = root.contains(document.activeElement);
            render();
            if (editing) focus(current);
        });
        let width;
        new ResizeObserver(([entry]) => {
            if (width === entry.contentRect.width) return;
            width = entry.contentRect.width;
            if (width) requestAnimationFrame(fit);
        }).observe(root);

        function reset() {
            blocks = [];
            current = 0;
            render();
            current = blocks.length - 1;
            input.setSelectionRange(0, 0);
        }
        reset();
        return {root, active, insert, insertFromSource, toggle, reset};
    }

    if (window.MemoBlockText && window.MemoBlockTable && window.MemoBlockLink) window.MemoBlockEditor = mount;
})();
