// Opposite elements are neutral. Routing one of the two triangles around
// the outside keeps all twelve links apart, even at the smallest size.
const ring = ['WATER', 'EARTH', 'FIRE', 'AIR', 'GRASS', 'ELECTRIC'];
const radius = 134;

function point(index) {
    const angle = index * Math.PI / 3;
    return {x: Math.round(radius * Math.sin(angle)), y: Math.round(-radius * Math.cos(angle))};
}

function offset(p, direction, distance) {
    const scale = distance / Math.hypot(direction.x, direction.y);
    return [p.x + direction.x * scale, p.y + direction.y * scale];
}

function route(i, j) {
    const a = point(i), b = point(j);
    const outer = i % 2 === 1 && j % 2 === 1;
    const direction = outer ? {x: a.x + b.x, y: a.y + b.y} : {x: b.x - a.x, y: b.y - a.y};
    const start = offset(a, direction, 44);
    const tip = offset(b, direction, outer ? 44 : -44);
    const end = offset(b, direction, outer ? 54 : -54);
    const line = outer
        ? `M${start} C${offset(a, direction, 156)} ${offset(b, direction, 156)} ${end}`
        : `M${start} L${end}`;
    const angle = Math.atan2(direction.y, direction.x) * 180 / Math.PI + (outer ? 180 : 0);
    return {line, tip: `translate(${tip}) rotate(${angle})`};
}

export function chartLinks(catalog) {
    const links = [];
    ring.forEach((from, i) => {
        ring.forEach((to, j) => {
            if (catalog[from].vs[to].percent > 100) links.push({from, to, ...route(i, j)});
        });
    });
    return links;
}

function svg(tag, attrs, label) {
    const node = document.createElementNS('http://www.w3.org/2000/svg', tag);
    for (const [key, value] of Object.entries(attrs)) node.setAttribute(key, value);
    if (label) node.textContent = label;
    return node;
}

function arrow({from, to, line, tip}) {
    const group = svg('g', {'data-from': from, 'data-to': to});
    group.append(svg('path', {d: line, fill: 'none', stroke: 'currentColor'}),
        svg('path', {d: 'M0 0 -16 -8 -13 0 -16 8Z', transform: tip, fill: 'currentColor'}));
    return group;
}

function badge(type, element, mine, choose) {
    const p = point(ring.indexOf(type));
    const group = svg('g', {
        transform: `translate(${p.x} ${p.y})`, 'data-element': type, role: 'button', tabindex: '0',
        'aria-label': (mine ? '내 속성 ' : '') + element.name, 'aria-pressed': 'false'
    });
    group.append(svg('circle', {r: 39, class: 'node-ring'}),
        svg('circle', {r: 35, class: 'node-face'}),
        svg('path', {d: element.icon, class: 'node-icon', transform: 'translate(-15 -26) scale(1.25)'}),
        svg('text', {y: 24}, element.name));
    if (mine) {
        const tag = svg('g', {transform: `translate(${offset({x: 0, y: 0}, p, 36)})`, class: 'node-me'});
        tag.append(svg('circle', {r: 14}), svg('text', {y: 5}, '나'));
        group.append(tag);
    }
    group.addEventListener('click', () => choose(type));
    group.addEventListener('keydown', event => {
        if (event.key !== 'Enter' && event.key !== ' ') return;
        event.preventDefault();
        if (!event.repeat) choose(type);
    });
    return group;
}

export function drawChart(elements, catalog, mine, describe) {
    const links = chartLinks(catalog).map(arrow);
    const nodes = ring.map(type => badge(type, elements[type], type === mine, choose));
    const reset = document.getElementById('map-reset');
    const focus = document.getElementById('element-focus');
    let selected;

    function choose(type) {
        selected = type === selected ? null : type;
        for (const link of links) {
            const {from, to} = link.dataset;
            link.classList.toggle('outgoing', selected === from);
            link.classList.toggle('incoming', selected === to);
            link.classList.toggle('muted', !!selected && selected !== from && selected !== to);
        }
        for (const node of nodes) {
            node.setAttribute('aria-pressed', String(node.dataset.element === selected));
        }
        reset.hidden = !selected;
        focus.replaceChildren(describe(selected || mine));
    }

    document.getElementById('element-links').replaceChildren(...links);
    document.getElementById('element-nodes').replaceChildren(...nodes);
    reset.onclick = () => {
        const previous = nodes[ring.indexOf(selected)];
        choose(null);
        previous?.focus({preventScroll: true});
    };
    choose(null);
    return () => choose(null);
}
