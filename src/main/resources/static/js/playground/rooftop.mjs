import {createWorld, walkingDirection} from './scene.mjs';
import {movement} from './controls.mjs';
import {wardrobe} from './wardrobe.mjs';

const el = id => document.getElementById(id);
const canvas = el('world'), feedback = el('feedback'), joinState = el('join-state');
const form = el('chat-form'), input = el('message'), log = el('chat-log'), report = el('report');
const action = el('interact'), wave = el('wave'), wardrobeButton = el('wardrobe-open');
let world, socket, online = false, self, mine, map, capacity, revision = 0, currentAction, gamePhase;
let previousChat = new Set(), selectedLine, draftInFlight, heartbeat, leaving = false;
let frameTimes = [];
const closet = wardrobe(send);
const clearInput = movement(el('stick'), () => online && !document.querySelector('dialog[open]'),
    (dx, dz) => send('move', walkingDirection(dx, dz)), interact);

function info(text) { feedback.textContent = text; }
function send(type, data = {}) {
    if (!online || socket?.readyState !== WebSocket.OPEN) return false;
    const now = performance.now();
    frameTimes = frameTimes.filter(t => now - t < 1010);
    if (frameTimes.length >= 10 || (type === 'move' && frameTimes.length >= 7)) {
        if (type !== 'move' && type !== 'ping') info('잠시 후 다시 시도해 주세요.');
        return false;
    }
    socket.send(JSON.stringify({type, ...data}));
    frameTimes.push(now);
    return true;
}
function controls(enabled) {
    online = enabled;
    wardrobeButton.disabled = wave.disabled = input.disabled = form.querySelector('button').disabled = !enabled;
    if (!enabled) action.disabled = true;
    el('presence').classList.toggle('online', enabled);
}
function joinMessage(text, retry, login) {
    joinState.hidden = false;
    el('join-text').textContent = text;
    el('retry').hidden = !retry;
    el('sign-in').hidden = !login;
}
function context() {
    if (!mine || !online) return;
    const near = (point, radius) => Math.hypot(point.x - mine.x, point.z - mine.z) <= radius;
    let title;
    if (mine.seated) { currentAction = 'sit'; title = '일어나기'; }
    else if (near(map.mirror, 2.45)) { currentAction = 'wear'; title = '거울 보기'; }
    else if (map.benches.some(p => near(p, 2.3))) { currentAction = 'sit'; title = '벤치에 앉기'; }
    else if (map.pads.some(p => near(p, 3))) {
        currentAction = ['play', 'show'].includes(gamePhase) ? null : 'lights';
        title = currentAction ? '빛 놀이 시작' : '빛 놀이 중';
    } else { currentAction = null; title = '벤치·발판·거울로 이동'; }
    action.textContent = title;
    action.disabled = !currentAction;
}
function openCloset() { if (online && mine) { clearInput(); closet.open(mine.look); } }
function interact() {
    if (currentAction === 'wear') openCloset();
    else if (currentAction) send(currentAction);
}
function lightState(game) {
    world?.light(game.lit);
    gamePhase = game.phase;
    const notice = el('light-notice');
    const labels = {
        show: '빛나는 발판 ' + game.length + '개의 순서를 기억하세요.',
        play: '같이 순서대로 밟아요 · ' + game.progress + ' / ' + game.length,
        won: '성공! 다음 순서에도 도전해 보세요.',
        lost: '순서가 달랐어요. 발판 옆에서 다시 시작할 수 있어요.'
    };
    const text = labels[game.phase] || '';
    if (notice.textContent !== text) notice.textContent = text;
    notice.hidden = !text;
}
function appendLine(line) {
    const row = document.createElement('li');
    row.dataset.id = line.id;
    const name = document.createElement('strong');
    name.textContent = line.name + (line.from === self ? ' · 나' : '');
    const text = document.createElement('p');
    text.textContent = line.text;
    row.append(name);
    if (line.from !== self) {
        const button = document.createElement('button');
        button.type = 'button';
        button.textContent = '신고';
        button.addEventListener('click', () => {
            selectedLine = line.id;
            el('reported-line').textContent = line.name + ' · ' + line.text;
            el('report-status').textContent = '';
            el('report-send').disabled = false;
            report.showModal();
        });
        row.append(button);
    }
    row.append(text);
    log.append(row);
}
function chatLines(lines, initial) {
    const scroll = log.scrollHeight - log.scrollTop - log.clientHeight < 40;
    const retained = new Set(lines.map(line => line.id));
    for (const row of Array.from(log.children)) if (!retained.has(row.dataset.id)) row.remove();
    for (const line of lines) {
        if (previousChat.has(line.id)) continue;
        appendLine(line);
        if (!initial) world?.say(line);
    }
    previousChat = retained;
    el('chat-empty').hidden = lines.length > 0;
    if (scroll || initial) log.scrollTop = log.scrollHeight;
}
function frame(state, initial = false) {
    if (state.revision <= revision) return;
    revision = state.revision;
    if (state.players) {
        mine = state.players.find(p => p.id === self);
        world?.setPlayers(state.players);
        el('presence').querySelector('span').textContent = state.players.length + ' / ' + capacity + '명';
    }
    if (state.chat) chatLines(state.chat, initial);
    lightState(state.lights);
    context();
}
function receive({type, data}) {
    if (type === 'welcome') {
        self = data.self; map = data.map; capacity = data.capacity;
        log.replaceChildren(); previousChat.clear(); revision = 0;
        world?.enter(map, self);
        controls(true);
        joinState.hidden = true;
        frame(data.state, true);
        if (!world) info('이 기기에서 3D 화면을 열 수 없어요. 옥상 대화는 이용할 수 있어요.');
    } else if (type === 'frame') frame(data);
    else if (type === 'saved') {
        if (mine) mine.look = data;
        closet.saved(); info('내 모습을 저장했어요.');
    } else if (type === 'sent') {
        if (input.value === draftInFlight) input.value = '';
        draftInFlight = undefined;
    } else if (type === 'reported') {
        report.close(); info('관리자에게 신고를 접수했어요.');
    } else if (type === 'error') {
        draftInFlight = undefined;
        closet.error(data);
        el('report-send').disabled = false;
        el('report-status').textContent = data;
        info(data);
    }
}
const closeReasons = {
    4003: '로그인 상태를 확인한 뒤 다시 입장해 주세요.',
    4004: '현재 IP에서는 옥상 놀이터를 이용할 수 없어요.',
    4008: '옥상이 가득 찼어요. 빈자리가 생기면 다시 입장해 주세요.',
    4009: '다른 탭이나 기기에서 이미 옥상에 있어요. 먼저 나간 뒤 다시 입장해 주세요.',
    4010: '동작이 너무 빨라 연결을 종료했어요. 잠시 후 다시 입장해 주세요.'
};
function connect() {
    if (socket && socket.readyState < WebSocket.CLOSING) return;
    controls(false);
    joinMessage('옥상 문을 여는 중이에요.', false, false);
    info('');
    frameTimes = [];
    const endpoint = new URL('/ws/playground', location.href);
    endpoint.protocol = location.protocol === 'https:' ? 'wss:' : 'ws:';
    const connection = new WebSocket(endpoint);
    socket = connection;
    connection.onmessage = event => { if (socket === connection) receive(JSON.parse(event.data)); };
    connection.onclose = event => {
        if (socket !== connection) return;
        controls(false);
        draftInFlight = undefined;
        clearInterval(heartbeat);
        if (leaving) return;
        for (const dialog of document.querySelectorAll('dialog[open]')) dialog.close();
        el('presence').querySelector('span').textContent = '연결 종료';
        joinMessage(closeReasons[event.code] || '옥상 연결이 끊겼어요. 다시 입장해 주세요.',
            ![4003, 4004].includes(event.code), [1006, 4003].includes(event.code));
    };
    clearInterval(heartbeat);
    heartbeat = setInterval(() => send('ping'), 18_000);
}
wardrobeButton.addEventListener('click', openCloset);
wave.addEventListener('click', () => send('wave'));
action.addEventListener('click', interact);
el('retry').addEventListener('click', connect);
canvas.addEventListener('click', event => { if (online && world?.nearMirrorClick(event, map)) openCloset(); });
form.addEventListener('submit', event => {
    event.preventDefault();
    if (draftInFlight !== undefined || !input.value.trim()) return;
    if (send('chat', {text: input.value.trim()})) draftInFlight = input.value;
});
el('report-send').addEventListener('click', () => {
    if (send('report', {id: selectedLine, reason: el('reason').value})) el('report-send').disabled = true;
});
document.querySelectorAll('[data-close]').forEach(btn => btn.addEventListener('click', () => el(btn.dataset.close).close()));
window.addEventListener('pagehide', () => {
    leaving = true;
    clearInput(); controls(false); clearInterval(heartbeat);
    socket?.close(1000, 'Left rooftop');
});
window.addEventListener('pageshow', event => { if (event.persisted) { leaving = false; connect(); } });
try { world = createWorld(canvas, el('labels')); } catch {
    canvas.setAttribute('aria-label', '이 브라우저의 3D 화면을 열 수 없습니다.');
}
connect();
