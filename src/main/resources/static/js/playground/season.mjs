import {battleStage} from './battle-stage.mjs?v=20261217-season';

const {api, el, row, panel, caption, button} = window.Study;
const title = value => el('h3', {}, value);

function ranks(items) {
    if (!items.length) return caption('아직 승리 기록이 없어요.');
    return el('ol', {}, items.map(item =>
        el('li', {}, row(el('strong', {}, item.name + (item.mine ? ' · 나' : '')), caption(item.wins + '승')))));
}

export async function season(target, signal) {
    const data = await api('/roof/season');
    if (signal.aborted) return;
    target.append(panel(title(data.month + ' 시즌'),
        caption('매월 한국 시간 기준으로 친구 대전 승수를 집계합니다. 동점이면 첫 승이 빠른 순서예요.'),
        caption('지난달 상위 3명에게 매월 1일 0시 10분에 옷장용 시즌 왕관을 드려요.'),
        row(el('strong', {}, '누적 출석 ' + data.visits + '일'), caption(data.crown ? '시즌 왕관 보유' : '시즌 왕관 도전 중')),
        title('이달의 상위 10명'), ranks(data.leaders), title('지난달의 주인공'), ranks(data.winners)));
}

// Reuse one renderer across tab changes so spectator mode does not exhaust WebGL contexts.
let arena;
const canvas = el('canvas', {class: 'roof-spectator', 'aria-label': '진행 중인 대전'});
export function watch(target, signal) {
    const list = row(), status = el('p', {role: 'status'}), scores = row();
    let selected, resolved, timer, matches = [], busy = false;
    if (signal.aborted) return;
    target.append(panel(title('실시간 관전'), caption('현재 진행 중인 친구 대전을 2초마다 갱신합니다. 선택한 기술은 턴이 끝난 후에만 공개됩니다.'),
        list, status, scores, canvas));
    canvas.hidden = true;
    const name = side => side.avatar.name;
    function health(side) {
        return el('div', {}, el('strong', {}, name(side) + ' · ' + side.hp + ' HP'),
            el('progress', {max:100, value:side.hp, 'aria-label':name(side) + ' 체력'}));
    }
    function show(match) {
        const animate = selected === match.id && resolved !== match.resolved;
        selected = match.id;
        resolved = match.resolved;
        status.textContent = match.turn + '턴 · ' + name(match.left) + ' 대 ' + name(match.right);
        scores.replaceChildren(health(match.left), health(match.right));
        for (const b of list.children) b.classList.toggle('primary', b.dataset.match === selected);
        try {
            canvas.hidden = false;
            arena ??= battleStage(canvas);
            arena.show(match.left, match.right, null, animate);
        } catch {
            arena?.pause();
            canvas.hidden = true;
            status.textContent += ' · 3D 미리보기를 사용할 수 없어 점수로 표시합니다.';
        }
    }
    function reset(message) {
        arena?.pause();
        canvas.hidden = true;
        status.textContent = message;
        scores.replaceChildren();
        list.replaceChildren();
        matches = [];
        selected = null;
    }
    async function update() {
        clearTimeout(timer);
        if (busy || signal.aborted || document.hidden) return;
        busy = true;
        try {
            const next = await api('/roof/live');
            if (signal.aborted || document.hidden) return;
            if (!next.length) {
                reset('관전할 경기가 없어요. 친구 대전이 시작되면 자동으로 표시됩니다.');
                return;
            }
            if (next.map(m => m.id).join() !== matches.map(m => m.id).join()) {
                list.replaceChildren(...next.map(m => {
                    const b = button(name(m.left) + ' vs ' + name(m.right), () => {
                        const match = matches.find(item => item.id === m.id);
                        if (match) show(match);
                    });
                    b.dataset.match = m.id;
                    return b;
                }));
            }
            matches = next;
            show(next.find(m => m.id === selected) || next[0]);
        } catch {
            if (!signal.aborted) reset('경기 정보를 다시 불러오고 있어요.');
        } finally {
            busy = false;
            if (!signal.aborted && !document.hidden) timer = setTimeout(update, 2000);
        }
    }
    const visibility = () => {
        if (document.hidden) { clearTimeout(timer); arena?.pause(); }
        else update();
    };
    document.addEventListener('visibilitychange', visibility);
    signal.addEventListener('abort', () => {
        clearTimeout(timer);
        arena?.pause();
        document.removeEventListener('visibilitychange', visibility);
    }, {once:true});
    update();
}
