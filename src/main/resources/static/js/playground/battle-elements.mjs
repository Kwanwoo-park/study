import {drawChart} from './battle-chart.mjs?v=20261214-map';

export const names = {
    PULSE: '별빛 파동', METEOR: '유성우', SHIELD: '달빛 장막', BLOOM: '새싹 회복',
    TIDE: '치유의 파도', FLAME: '불꽃 씨앗', QUAKE: '대지 울림',
    GUST: '돌개바람', VOLT: '별빛 번개', ROOT: '가시덩굴'
};

const elements = {
    WATER: {name: '물', icon: 'M12 2C9 7 4 11 4 15a8 8 0 0 0 16 0c0-4-5-8-8-13ZM8 15a4 4 0 0 0 4 4'},
    FIRE: {name: '불', icon: 'M11 2C12 8 4 9 4 15a8 8 0 0 0 16 0c0-3-1-5-3-7 0 2-1 4-3 5 2-5 0-8-3-11ZM12 14c-1 3-3 4-3 6a3 3 0 0 0 6 0q0-3-3-6Z'},
    EARTH: {name: '흙', icon: 'M2 20 10 4l5 10 3-5 5 11ZM7 10l3 3 3-3M12 20l3-6'},
    AIR: {name: '공기', icon: 'M3 8h10a3 3 0 1 0-3-3M2 12h17a3 3 0 0 0 0-6M5 16h9a3 3 0 1 1-3 3'},
    ELECTRIC: {name: '전기', icon: 'M14 2 4 14h7l-1 8 10-12h-7Z'},
    GRASS: {name: '풀', icon: 'M6 18C1 7 16 7 21 3c0 12-5 19-15 15ZM3 22l12-12M10 15v-4M10 15h5'}
};

const el = id => document.getElementById(id);

export function skillText(move, {damage, boosted}) {
    switch (move) {
        case 'TIDE': return '피해 ' + damage + ' · 명중 시 체력 +12';
        case 'FLAME': return '3턴 동안 매 턴 화상 피해 ' + damage;
        case 'QUAKE': return '피해 ' + damage + ' · 방어 시 관통 ' + boosted;
        case 'GUST': return '피해 ' + damage + ' · 상대가 별을 쓰면 ' + boosted;
        case 'VOLT': return '피해 ' + damage + ' · 상대의 남은 별 −1';
        case 'ROOT': return '피해 ' + damage + ' · 이번 턴 상대 회복 차단';
    }
}

export function elementTag(tag, element) {
    tag.dataset.element = element || '';
    tag.textContent = elements[element]?.name ?? '랜덤';
}

function advantage(badge, power) {
    const state = power.percent > 100 ? '유리' : power.percent < 100 ? '불리' : '대등';
    badge.dataset.state = state;
    badge.textContent = state + ' ×' + power.percent / 100;
}

function rowFor(element, skill, mine) {
    const row = document.createElement('div');
    row.dataset.element = element;
    row.className = 'element-row';
    const icon = el('battle-special').querySelector('svg').cloneNode(true);
    icon.querySelector('path').setAttribute('d', elements[element].icon);
    const info = document.createElement('div');
    const title = document.createElement('strong');
    title.textContent = elements[element].name + ' · ' + names[skill.move] + (mine ? '  (나)' : '');
    const description = document.createElement('small');
    description.textContent = skillText(skill.move, skill.vs[element]);
    info.append(title, description);
    const matchups = document.createElement('div');
    matchups.className = 'element-pairs';
    for (const stronger of [true, false]) {
        const rivals = Object.keys(elements).filter(other =>
            stronger ? skill.vs[other].percent > 100 : skill.vs[other].percent < 100);
        const pair = document.createElement('span');
        pair.textContent = (stronger ? '강함  ' : '약함  ') + rivals.map(e => elements[e].name).join('·');
        matchups.append(pair);
    }
    row.append(icon, info, matchups);
    return row;
}

export function battleElements() {
    const chart = el('battle-chart'), toggle = el('chart-toggle'), special = el('battle-special');
    let catalog, mine, resetChart;

    function showChart(open) {
        if (open) {
            resetChart?.();
            el('element-guide').open = false;
        } else if (chart.contains(document.activeElement)) {
            toggle.focus({preventScroll: true});
        }
        chart.hidden = !open;
        toggle.setAttribute('aria-expanded', String(open));
        toggle.textContent = open ? '돌아가기' : '상성표';
        el('battle').scrollTop = 0;
    }

    toggle.addEventListener('click', () => showChart(chart.hidden));

    return {
        configure(skills) {
            catalog = skills;
            mine = null;
        },
        setPlayer(element) {
            if (!element || mine === element) return;
            mine = element;
            const skill = catalog[mine];
            special.dataset.move = skill.move;
            special.dataset.element = mine;
            special.querySelector('path').setAttribute('d', elements[mine].icon);
            el('special-name').textContent = names[skill.move] + ' · 별 1개';
            el('my-element').replaceChildren(rowFor(mine, skill, false));
            const describe = type => rowFor(type, catalog[type], type === mine);
            el('element-list').replaceChildren(...Object.keys(elements).map(describe));
            resetChart = drawChart(elements, catalog, mine, describe);
        },
        closeChart() {
            if (chart.hidden) return false;
            showChart(false);
            return true;
        },
        opponent(element) {
            const badge = document.createElement('span');
            badge.className = 'affinity';
            advantage(badge, catalog[mine].vs[element]);
            return badge;
        },
        update(me, rival) {
            const skill = catalog[mine];
            const power = skill.vs[rival.avatar.element];
            advantage(special.querySelector('.affinity'), power);
            let text = skillText(skill.move, power);
            if (skill.move === 'FLAME' && rival.burnTurns) text = '상대가 이미 화상 상태예요';
            else if (me.last === skill.move) text = '한 턴 쉬면 다시 쓸 수 있어요';
            else if (!me.stars) text = '별 1개를 모아 주세요';
            special.querySelector('small').textContent = text;

            const enemy = catalog[rival.avatar.element];
            const incoming = enemy.vs[mine];
            el('battle-rule').textContent = me.burnTurns
                ? '방어해도 화상으로 턴마다 체력이 ' + incoming.damage + ' 줄어요.'
                : '상대 ' + names[enemy.move] + ' · ' + skillText(enemy.move, incoming);
        }
    };
}
