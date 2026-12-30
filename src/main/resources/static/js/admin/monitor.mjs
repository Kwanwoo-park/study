// Monitor tables may contain links and buttons. Other values stay text nodes.
export function monitorView({document, StudyUI}, prefix) {
    const el = id => document.getElementById(prefix + '-' + id);
    const node = (tag, text, className) => StudyUI.el(tag, {class: className}, text == null || text === '' ? null : String(text));
    function tableRow(cells, heading = false) {
        return StudyUI.el('tr', {}, cells.map(value => heading
            ? StudyUI.el('th', {scope: 'col'}, value)
            : StudyUI.el('td', {}, typeof value?.addEventListener === 'function' ? value : String(value ?? '미확인'))));
    }
    function cardHeader(title, badge, tone = '') {
        return StudyUI.el('div', {class: 'event-log-card-header'},
            node('h2', title), node('span', badge, ('event-log-badge ' + tone).trim()));
    }
    return {el, node, tableRow, cardHeader};
}

// Resume a single timer when a monitor is restored from the back/forward cache.
export function autoRefresh(env, checkbox, delay, reload) {
    const refresh = () => {
        if (checkbox.checked && !env.document.hidden) return reload();
    };
    let timer = env.setInterval(refresh, delay);
    env.addEventListener('pagehide', () => {
        env.clearInterval(timer);
        timer = null;
    });
    env.addEventListener('pageshow', event => {
        if (event.persisted && timer === null) timer = env.setInterval(refresh, delay);
    });
    return refresh;
}
