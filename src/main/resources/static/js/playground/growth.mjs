const names = {WATER: '물', FIRE: '불', EARTH: '흙', AIR: '공기', ELECTRIC: '전기', GRASS: '풀'};
const results = {win: '승리', loss: '패배', draw: '무승부'};
const byId = id => document.getElementById(id);

function text(tag, value) {
    const node = document.createElement(tag);
    node.textContent = value;
    return node;
}

export function growthLog(send) {
    const dialog = byId('growth'), open = byId('growth-open'), status = byId('growth-status');
    const buttons = dialog.querySelectorAll('[data-list]');
    const list = byId('growth-list');
    let tab = 'battles', data;

    function render() {
        buttons.forEach(button => button.setAttribute('aria-pressed', String(button.dataset.list === tab)));
        list.replaceChildren();
        if (!data) return;
        const ranked = tab === 'weekly';
        byId('growth-note').textContent = ranked
            ? '월요일 0시부터 · 회원 대전 승리 수 상위 10명 (한국 시간)'
            : '최근 20경기 · 한 턴을 마쳐야 경험치와 승수가 쌓여요.';
        if (!data[tab].length) list.append(text('li', '아직 기록이 없어요.'));
        data[tab].forEach((entry, index) => {
            const row = document.createElement('li');
            if (ranked) {
                row.append(text('strong', (index + 1) + '위  ' + entry.name), text('span', entry.wins + '승'));
            } else {
                const title = text('strong', results[entry.result] + ' · ' + entry.rival);
                const detail = names[entry.element] + ' vs ' + names[entry.against] + ' · ' + entry.turns + '턴';
                const item = document.createElement('div');
                item.append(title, text('small', detail + ' · +' + entry.xp + ' XP'), text('small', entry.date));
                row.append(item);
                if (entry.online) {
                    const invite = text('button', '재대결 신청');
                    invite.type = 'button';
                    invite.onclick = () => {
                        if (send('battle', {action: 'challenge', to: entry.online})) dialog.close();
                        else status.textContent = '잠시 후 다시 신청해 주세요.';
                    };
                    row.append(invite);
                }
            }
            list.append(row);
        });
    }

    open.addEventListener('click', () => {
        if (!send('progress')) status.textContent = '잠시 후 다시 열어 주세요.';
        dialog.showModal();
    });
    buttons.forEach(button => button.addEventListener('click', () => {
        tab = button.dataset.list;
        render();
    }));
    return {
        failed(message) { status.textContent = message; },
        receive(snapshot) {
            data = snapshot;
            status.textContent = '';
            open.textContent = 'Lv.' + data.level + ' · 기록';
            byId('growth-level').textContent = '레벨 ' + data.level + ' · ' + data.xp + ' XP  /  다음 레벨까지 ' + (50 - data.xp % 50) + ' XP';
            byId('growth-meter').value = data.xp % 50;
            byId('growth-mission').textContent = '출석 +10 XP ✓  ·  오늘 첫 경기 +25 XP ' + (data.daily ? '✓' : '도전 중');
            byId('growth-reward').textContent = data.level >= 2 ? '빛 고리 획득! 내 옷장에서 착용해 보세요.' : '레벨 2 보상 · 빛 고리';
            byId('growth-mastery').replaceChildren(...data.mastery.map(item =>
                text('p', names[item.element] + ' 숙련도 · ' + item.xp + ' XP · ' + item.matches + '전 ' + item.wins + '승')));
            render();
        }
    };
}
