(() => {
    const hub = document.getElementById('personal-hub');
    if (!hub) return;

    const results = hub.querySelector('[aria-live]');
    let controller;
    // The feeds also serve full search results. Limit only the collapsed home preview.
    function preview(sections) {
        const items = sections.flatMap(section => section.items);
        const recent = (type, label, count = 2) => items.filter(item => item.type === type).slice(0, count)
            .map(item => ({...item, detail: [label, item.detail].filter(Boolean).join(' · ')}));
        return [
            {title: '주요 일정', items: [
                ...recent('TODAY', '오늘 할 일'), ...recent('MEETING', '약속'), ...recent('OVERDUE', '기한 지남', 1)
            ]},
            {title: '최근 활동', items: [...recent('CHAT', '답장'), ...recent('MEMO', '메모')]}
        ].filter(section => section.items.length);
    }

    async function load() {
        if (!hub.open) return;
        controller?.abort();
        controller = new AbortController();
        const {signal} = controller;
        results.textContent = '불러오는 중…';
        const {sections, partial} = await SearchSections.load('', 'ALL', signal);
        if (!signal.aborted) SearchSections.render(results, {sections: preview(sections), partial});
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
