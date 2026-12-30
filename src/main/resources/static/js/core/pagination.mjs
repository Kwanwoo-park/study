// The API indexes pages from zero. Some endpoints provide explicit navigation flags.
export function renderPager(container, {page, totalPages, hasPrevious = page > 0, hasNext = page + 1 < totalPages},
                            select, {compact = false, infoClass = '', suffix = '', highlightNext = false} = {}) {
    const {el} = StudyUI;
    const button = (label, selected, enabled, primary = false) => el('button', {
        type: 'button',
        class: 'btn btn-outline-' + (primary ? 'primary' : 'secondary') + (compact ? ' btn-sm' : ''),
        disabled: !enabled,
        onclick: () => select(selected)
    }, label);
    container.replaceChildren(
        button('이전', page - 1, hasPrevious),
        el('span', {class: infoClass}, `${page + 1} / ${Math.max(totalPages, 1)}${suffix}`),
        button('다음', page + 1, hasNext, highlightNext)
    );
}
