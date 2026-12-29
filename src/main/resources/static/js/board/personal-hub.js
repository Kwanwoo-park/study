(() => {
    const hub = document.getElementById('personal-hub');
    if (!hub) return;

    const results = hub.querySelector('[aria-live]');
    let controller;
    const settings = document.getElementById('hub-settings');
    // The indices are persisted by WorkspaceService, independent of which sections have items today.
    const types = ['TODAY', 'OVERDUE', 'CHAT', 'MEMO', 'MEETING', 'TASK', 'VIDEO'];
    const titles = ['오늘 할 일', '기한이 지난 할 일', '내 메시지에 온 답장', '최근 편집한 메모', '다가오는 약속', '내 그룹 할 일', '보던 영상'];
    const defaults = () => ({order: types.map((_, index) => index), hidden: []});

    function preview(sections, layout) {
        const items = sections.flatMap(section => section.items);
        return layout.order.filter(id => !layout.hidden.includes(id)).map(id => ({
            title: titles[id],
            items: items.filter(item => item.type === types[id]).slice(0, 2),
        })).filter(section => section.items.length);
    }

    settings.addEventListener('click', async () => {
        const {api, dialog, el, row, button, notify} = Study;
        settings.disabled = true;
        try {
            let layout = await api('/layout');
            const list = el('fieldset', {class:'feed-resume-settings'});
            const move = (from, to) => {
                const order = layout.order;
                [order[from], order[to]] = [order[to], order[from]];
                draw();
                list.querySelectorAll('input')[to].focus();
            };
            function draw() {
                list.replaceChildren(...layout.order.map((id, i) => {
                    const check = el('input', {type: 'checkbox', checked: !layout.hidden.includes(id)});
                    check.onchange = () => {
                        layout.hidden = layout.hidden.filter(other => other !== id);
                        if (!check.checked) layout.hidden.push(id);
                    };
                    const up = button('위로', () => move(i, i - 1));
                    const down = button('아래로', () => move(i, i + 1));
                    up.disabled = !i;
                    down.disabled = i === layout.order.length - 1;
                    up.setAttribute('aria-label', titles[id] + ' 위로');
                    down.setAttribute('aria-label', titles[id] + ' 아래로');
                    return row(el('label', {class: 'studio-grow'}, check, ' ' + titles[id]), up, down);
                }));
            }
            draw();
            const reset = button('기본값', () => { layout = defaults(); draw(); });
            const modal = dialog('오늘 이어서 하기', list, row(reset, button('저장', async () => {
                list.disabled = reset.disabled = true;
                try {
                    await api('/layout', 'PUT', layout);
                    modal.close();
                    load(layout);
                } finally { list.disabled = reset.disabled = false; }
            }, 'primary')));
            modal.guard = () => !list.disabled;
        } catch (e) { notify(e); }
        finally { settings.disabled = false; }
    });

    async function load(saved) {
        if (!hub.open) return;
        controller?.abort();
        controller = new AbortController();
        const {signal} = controller;
        results.textContent = '불러오는 중…';
        try {
            const preferences = saved || Promise.resolve(fetch('/api/studio/layout', {signal, cache: 'no-store'})).then(response => {
                if (!response.ok) throw new Error();
                return response.json();
            });
            const [{sections, partial}, layout] = await Promise.all([SearchSections.load('', 'ALL', signal), preferences]);
            if (signal.aborted) return;
            if (layout.hidden.length === types.length) results.textContent = '모든 항목이 숨겨져 있습니다. 설정에서 표시할 항목을 선택하세요.';
            else SearchSections.render(results, {sections: preview(sections, layout), partial});
        } catch {
            if (!signal.aborted) results.replaceChildren('설정을 불러오지 못했습니다.', Study.button('다시 시도', () => load()));
        }
    }

    function syncVisibility() {
        if (!hub.open) {
            controller?.abort();
            controller = null;
        } else if (!controller) {
            load();
        }
    }

    hub.addEventListener('toggle', syncVisibility);
    syncVisibility();
})();
