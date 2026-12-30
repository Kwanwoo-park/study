export const incidents = '/admin/system/incidents';
export const at = stamp => stamp ? stamp.slice(0, 19).replace('T', ' ') : '—';

export function opsComponents({el}) {
    const title = name => el('h2', {}, name);
    const empty = message => el('p', {class:'ops-empty'}, message);
    const badge = (value, tone) => el('span', {class:tone ? 'ops-badge is-' + tone : 'ops-badge'}, value);
    const metrics = entries => el('div', {class:'ops-metrics'}, entries.map(([name, value]) =>
        el('div', {}, el('span', {}, name), el('strong', {}, value))));
    return {title, empty, badge, metrics};
}
