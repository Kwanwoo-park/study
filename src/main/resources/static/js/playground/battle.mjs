import {battleStage} from './battle-stage.mjs?v=20261214-elements';
import {battleElements, elementTag, names} from './battle-elements.mjs?v=20261214-map';

const results = {win: '승리!', loss: '패배', draw: '무승부'};
const cloud = {id: 'cloud', name: '몽실이'};
const el = id => document.getElementById(id);

function available(move, me, rival) {
    if (move === 'PULSE') return true;
    if (move === 'METEOR') return me.stars === 3;
    if (move === 'SHIELD') return me.last !== 'SHIELD';
    if (move === 'BLOOM') return me.hp < 100 && me.heals > 0;
    return me.stars > 0 && me.last !== move && (move !== 'FLAME' || rival.burnTurns === 0);
}

function effect(side) {
    const heal = side.restored ? '+' + side.restored : '';
    const damage = side.damage ? '−' + side.damage : '';
    return [heal, damage].filter(Boolean).join(' ');
}

function summary(side) {
    const direct = side.damage - side.burnDamage;
    const parts = [names[side.last]];
    if (side.restored) parts.push('회복 +' + side.restored);
    if (direct) parts.push('피격 −' + direct);
    if (side.burnDamage) parts.push('화상 −' + side.burnDamage);
    if (side.healBlocked) parts.push('회복 차단');
    if (side.lostStars) parts.push('별 −1');
    return parts.join(' · ');
}

export function rooftopBattle(send, focus, info) {
    const dialog = el('battle'), openButton = el('battle-open'), closeButton = el('battle-close');
    const clock = el('battle-clock'), players = el('battle-players'), invite = el('battle-invite');
    const skills = [...dialog.querySelectorAll('[data-move]')];
    const elements = battleElements();
    const hits = [...dialog.querySelectorAll('.battle-hit')];
    const sides = [0, 1].map(() => {
        const side = el('battle-side').content.firstElementChild.cloneNode(true);
        dialog.querySelector('.battle-sides').append(side);
        return side;
    });
    let mine, roster = [], match, arena, timer, deadline, animation;
    let waiting = false, confirming = false, lastRoster;

    function show() {
        if (!dialog.open) {
            focus(true);
            dialog.showModal();
            dialog.scrollTop = 0;
        }
        invite.hidden = true;
        render();
    }

    function reset() {
        elements.closeChart();
        clearInterval(timer);
        clearTimeout(animation);
        match = animation = null;
        lastRoster = null;
        waiting = confirming = false;
        invite.hidden = true;
        openButton.classList.remove('has-invite');
        el('battle-error').textContent = '';
        for (const hit of hits) hit.hidden = true;
    }

    function close() {
        reset();
        arena?.pause();
        dialog.close();
        focus(false);
    }

    function command(action, data = {}) {
        if (waiting) return;
        const packet = {action, ...data};
        if (match) packet.id = match.id;
        if (!send('battle', packet, true)) {
            error('잠시 후 다시 시도해 주세요.');
            return;
        }
        el('battle-error').textContent = '';
        waiting = true;
        controls();
    }

    function error(message) {
        waiting = false;
        if (!dialog.open) return info(message);
        el('battle-error').textContent = message;
        controls();
    }

    function rosterList() {
        const peers = roster.filter(p => p.id !== mine.id);
        const key = JSON.stringify(peers.map(p => [p.id, p.name, p.battling]));
        if (lastRoster === key) return;
        lastRoster = key;
        const distance = p => Math.hypot(p.x - mine.x, p.z - mine.z);
        players.replaceChildren(...peers.sort((a, b) => distance(a) - distance(b)).map(peer => {
            const row = document.createElement('div');
            const label = document.createElement('strong');
            label.textContent = label.title = peer.name;
            const button = document.createElement('button');
            button.type = 'button';
            button.textContent = peer.battling ? '배틀 중' : '신청';
            button.setAttribute('aria-label', peer.name + ' · 배틀 ' + (peer.battling ? '중' : '신청'));
            button.dataset.busy = String(peer.battling);
            button.disabled = waiting || peer.battling;
            button.addEventListener('click', () => command('challenge', {to: peer.id}));
            const tag = document.createElement('span');
            tag.className = 'element-tag';
            elementTag(tag, peer.element);
            row.append(tag, label, elements.opponent(peer.element), button);
            return row;
        }));
    }

    function displaySide(side, index, animate) {
        const box = sides[index];
        const label = box.querySelector('strong');
        label.title = side.avatar.name;
        label.textContent = (index ? '' : '나 · ') + side.avatar.name;
        const meter = box.querySelector('meter');
        meter.value = side.hp;
        meter.setAttribute('aria-label', (index ? '상대' : '내') + ' 체력');
        meter.style.setProperty('--hp', side.hp > 50 ? '#6fe8bd' : side.hp > 25 ? '#ffcd66' : '#ff827a');
        box.querySelector('.fighter-hp').textContent = side.hp + ' / 100';
        elementTag(box.querySelector('.element-tag'), side.avatar.element);
        const stars = box.querySelector('.fighter-stars');
        stars.textContent = '★'.repeat(side.stars) + '☆'.repeat(3 - side.stars);
        stars.setAttribute('aria-label', '별 ' + side.stars + '개');
        const burn = box.querySelector('.fighter-burn');
        burn.hidden = !side.burnTurns || Boolean(match?.result);
        burn.textContent = burn.hidden ? '' : '화상 ' + side.burnTurns + '턴 남음';
        const hit = hits[index];
        hit.hidden = !animate || !effect(side);
        if (!hit.hidden) {
            hit.classList.toggle('burning', !burn.hidden);
            hit.textContent = effect(side);
            if (!matchMedia('(prefers-reduced-motion: reduce)').matches) {
                hit.animate?.([{opacity: 0}, {opacity: 1, offset: .25}, {opacity: 0, translate: '0 -26px'}],
                    {duration: 810, delay: 360, fill: 'both'});
            }
        }
    }

    function displayStage(animate) {
        const ready = avatar => ({avatar, hp: 100, stars: 1});
        const me = match?.me ?? ready(mine);
        const rival = match?.rival ?? ready(cloud);
        displaySide(me, 0, animate);
        displaySide(rival, 1, animate);
        if (arena === undefined) {
            try { arena = battleStage(el('battle-canvas')); }
            catch { arena = null; }
        }
        if (arena) {
            arena.show(me, rival, match?.result, animate);
        } else {
            const fallback = el('battle-fallback');
            fallback.hidden = false;
            fallback.firstElementChild.textContent = '나';
            fallback.lastElementChild.textContent = rival.avatar.id === 'cloud' ? '☁' : '상대';
        }
    }

    function countdown() {
        const seconds = Math.max(0, Math.ceil((deadline - performance.now()) / 1000));
        clock.textContent = seconds + '초';
        clock.classList.toggle('urgent', seconds <= 5);
    }

    function controls() {
        closeButton.disabled = waiting;
        el('battle-practice').disabled = waiting;
        for (const button of players.querySelectorAll('button')) button.disabled = waiting || button.dataset.busy === 'true';
        for (const id of ['battle-accept', 'battle-decline', 'battle-forfeit']) el(id).disabled = waiting;
        if (!match?.turn) return;
        const ended = match.phase === 'finished';
        el('battle-confirm').hidden = ended || !confirming;
        el('battle-skills').hidden = el('battle-rule').hidden = ended || confirming;
        el('battle-finish').hidden = !ended;
        const status = el('battle-status');
        if (ended) {
            status.textContent = results[match.result] + ' · ' + match.reason;
            el('battle-again').textContent = match.rival.avatar.id === 'cloud' ? '다시 연습' : '상대 선택';
            return;
        }
        if (animation) status.textContent = match.resolved + '턴 결과';
        else if (match.selected) status.textContent = names[match.selected] + ' 선택 · 상대를 기다리고 있어요';
        else status.textContent = waiting ? '선택을 보내고 있어요…' : '이번 턴에 사용할 기술을 고르세요';
        for (const button of skills) {
            const move = button.dataset.move;
            button.classList.toggle('selected', match.selected === move);
            button.disabled = Boolean(animation || waiting || match.selected || !available(move, match.me, match.rival));
            if (move === 'BLOOM') button.querySelector('small').textContent = '체력 +30 · ' + match.me.heals + '회 남음';
            if (move === 'SHIELD') button.querySelector('small').textContent =
                match.me.last === move ? '한 턴 쉬어야 해요' : '방어 · 12 반사 · 별 +1';
        }
        elements.update(match.me, match.rival);
    }

    function render(animate = false) {
        const playing = match?.phase === 'playing';
        const incoming = match?.phase === 'incoming';
        const pending = incoming || match?.phase === 'outgoing';
        el('battle-lobby').hidden = Boolean(match);
        el('battle-offer').hidden = !pending;
        el('battle-game').hidden = !match?.turn;
        el('battle-turn').hidden = !match?.turn;
        clock.hidden = !playing && !pending;
        closeButton.textContent = playing ? '기권' : '×';
        closeButton.classList.toggle('playing', playing);
        closeButton.setAttribute('aria-label', playing ? '배틀 기권' : '배틀 닫기');
        if (!match) rosterList();
        if (pending) {
            el('offer-title').textContent = match.rival.avatar.name + (incoming ? '님이 배틀을 신청했어요!' : '님의 수락을 기다리고 있어요.');
            el('battle-accept').hidden = !incoming;
            el('battle-decline').textContent = incoming ? '거절' : '신청 취소';
        }
        if (match?.turn) {
            el('battle-turn').textContent = match.turn + ' / ' + match.turnLimit + '턴';
            el('battle-outcome').textContent = match.resolved
                ? '나 · ' + summary(match.me) + '\n상대 · ' + summary(match.rival)
                : '고유기와 장막은 각각 한 턴씩 쉬어요. 30초 안에 선택하세요.';
        }
        displayStage(animate);
        controls();
    }

    function receive(view) {
        const animate = view.resolved > 0 && (match?.id !== view.id || match.resolved !== view.resolved);
        clearInterval(timer);
        el('battle-error').textContent = '';
        if (view.result === 'cancelled') {
            // Only a challenger still looking for an opponent needs the player list.
            if (dialog.open && match?.phase === 'outgoing' && !waiting) {
                reset();
                render();
                el('battle-error').textContent = view.reason;
            } else {
                if (dialog.open) close();
                else reset();
                info(view.reason);
            }
            return;
        }
        waiting = false;
        if (match?.phase !== view.phase || animate) {
            elements.closeChart();
            dialog.scrollTop = 0;
        }
        match = view;
        deadline = performance.now() + view.remainingMs;
        if (!view.result) { countdown(); timer = setInterval(countdown, 250); }
        if (view.phase === 'incoming' && !dialog.open) {
            el('invite-text').textContent = view.rival.avatar.name + '님의 배틀 신청';
            openButton.classList.add('has-invite');
            invite.hidden = false;
            return;
        }
        if (animate) {
            clearTimeout(animation);
            animation = setTimeout(() => {
                animation = null;
                for (const hit of hits) hit.hidden = true;
                controls();
            }, 1150);
        }
        if (dialog.open) render(animate);
        else show();
    }

    function decline() { command(match.phase === 'incoming' ? 'decline' : 'cancel'); }
    function dismiss() {
        if (elements.closeChart()) return;
        if (waiting) return;
        if (match?.phase === 'playing') {
            confirming = !confirming;
            controls();
            if (confirming) el('battle-stay').focus();
        } else if (match && !match.result) decline();
        else close();
    }

    dialog.addEventListener('cancel', event => { event.preventDefault(); dismiss(); });
    openButton.addEventListener('click', show);
    el('invite-view').addEventListener('click', show);
    closeButton.addEventListener('click', dismiss);
    el('battle-practice').addEventListener('click', () => command('practice'));
    el('battle-accept').addEventListener('click', () => command('accept'));
    el('battle-decline').addEventListener('click', decline);
    el('battle-stay').addEventListener('click', dismiss);
    el('battle-forfeit').addEventListener('click', () => command('forfeit'));
    el('battle-back').addEventListener('click', close);
    el('battle-again').addEventListener('click', () => {
        const practice = match.rival.avatar.id === 'cloud';
        reset();
        render();
        if (practice) command('practice');
    });
    for (const button of skills) button.addEventListener('click', () => {
        command('move', {turn: match.turn, move: button.dataset.move});
    });

    return {
        receive, error,
        configure: elements.configure,
        roster(all, self) {
            roster = all;
            mine = all.find(player => player.id === self);
            if (mine) elements.setPlayer(mine.element);
            openButton.disabled = !mine;
            if (mine && dialog.open && !match) rosterList();
        },
        disconnect() {
            if (dialog.open) close();
            else reset();
            openButton.disabled = true;
            roster = [];
            mine = lastRoster = null;
        }
    };
}
