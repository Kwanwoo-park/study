import {createWorld, walkingDirection} from './scene.mjs?v=20261219-collab';
import {rooftopBattle} from './battle.mjs?v=20261219-collab';
import {growthLog} from './growth.mjs?v=20261219-collab';
import {movement} from './controls.mjs';
import {wardrobe} from './wardrobe.mjs?v=20261219-collab';
import {chatHistory} from './chat-history.mjs';
import {rooftopVoice} from './voice.mjs?v=20261230-rtc';

const el = id => document.getElementById(id);
const canvas = el('world'), feedback = el('feedback'), joinState = el('join-state');
const form = el('chat-form'), input = el('message'), log = el('chat-log'), report = el('report');
const action = el('interact'), wave = el('wave'), wardrobeButton = el('wardrobe-open');
let world, socket, online = false, self, mine, map, capacity, revision = 0, currentAction, gamePhase;
let selectedLine, draftInFlight, heartbeat, leaving = false;
let characterName;
let frameTimes = [];
const growth = growthLog(send);
const closet = wardrobe(send);
const voice = rooftopVoice((type, data) => send(type, data, true));
const history = chatHistory(log, chatRow, before => send('history', before ? {before} : {}), chatStatus);
const clearInput = movement(el('stick'), () => online && !document.querySelector('dialog[open]'),
    (dx, dz) => send('move', walkingDirection(dx, dz)), interact);
const battle = rooftopBattle(send, active => {
    if (active) clearInput();
    world?.pause(active);
}, info);

function info(text) { feedback.textContent = text; }
function send(type, data = {}, quiet = false) {
    if (!online || socket?.readyState !== WebSocket.OPEN) return false;
    const now = performance.now();
    if (type !== 'ping') {
        frameTimes = frameTimes.filter(t => now - t < 60050);
        const recent = frameTimes.filter(t => now - t < 1010).length;
        const moving = type === 'move' && (data.dx !== 0 || data.dz !== 0);
        if (recent >= 5 || frameTimes.length >= 120 || (moving && (recent >= 3 || frameTimes.length >= 100))) {
            if (!quiet && type !== 'move') info('잠시 후 다시 시도해 주세요.');
            return false;
        }
        frameTimes.push(now);
    }
    socket.send(JSON.stringify({type, ...data}));
    return true;
}
function controls(enabled) {
    if (enabled && !online) window.dispatchEvent(new Event('roof-ready'));
    online = enabled;
    el("growth-open").disabled = wardrobeButton.disabled = wave.disabled = input.disabled = form.querySelector('button').disabled = !enabled;
    if (!enabled) {
        action.disabled = true;
        battle.disconnect();
        voice.disconnect();
    }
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
function openCloset() { if (online && mine) { clearInput(); closet.open(mine, characterName); } }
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
function chatStatus(message, retry = false, empty = false) {
    el('history-status').textContent = message;
    el('history-retry').hidden = !retry;
    el('chat-empty').hidden = !empty;
}
function chatRow(line, row = document.createElement('li')) {
    row.replaceChildren();
    const own = line.mine || line.from === self;
    const name = document.createElement('strong');
    name.textContent = line.name + (own ? ' · 나' : '');
    const text = document.createElement('p');
    text.textContent = line.text;
    row.append(name);
    if (!own) {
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
    return row;
}
function frame(state) {
    if (state.revision <= revision) return;
    revision = state.revision;
    if (state.players) {
        mine = state.players.find(p => p.id === self);
        world?.setPlayers(state.players);
        battle.roster(state.players, self);
        voice.roster(state.players);
        el('presence').querySelector('span').textContent = state.players.length + ' / ' + capacity + '명';
    }
    if (state.chat?.length) {
        history.live(state.chat);
        for (const line of state.chat) world?.say(line);
        el('chat-empty').hidden = true;
        el('chat-live').textContent = state.chat.map(line => line.name + ' · ' + line.text).join('\n');
    }
    lightState(state.lights);
    context();
}
function receive({type, data}) {
    if (type === 'welcome') {
        self = data.self; map = data.map; capacity = data.capacity;
        characterName = data.characterName;
        battle.configure(data.skills);
        history.reset();
        el('chat-live').textContent = '';
        revision = 0;
        world?.enter(map, self);
        controls(true);
        voice.connect(self);
        joinState.hidden = true;
        frame(data.state);
        if (!world) info('이 기기에서 3D 화면을 열 수 없어요. 옥상 대화는 이용할 수 있어요.');
    } else if (type === 'progress' || type === 'presetSaved') {
        growth.receive(data);
        closet.progress(data, type === 'presetSaved');
    } else if (type === 'progressError') {
        growth.failed(data);
    } else if (type === 'frame') {
        frame(data);
    } else if (type === 'battle') {
        battle.receive(data);
    } else if (type === 'battleError') {
        battle.error(data);
    } else if (type === 'history') {
        history.page(data);
    } else if (type === 'historyError') {
        history.failed(data);
    } else if (type === 'voiceSignal') {
        voice.signal(data);
    } else if (type === 'voiceRetry') {
        voice.retry(data);
    } else if (type === 'voiceError') {
        voice.error(data);
    } else if (type === 'avatarSaved') {
        characterName = data.characterName;
        if (mine) mine.look = data.look;
        closet.saved(); info('캐릭터 설정을 저장했어요.');
    } else if (type === 'saved') {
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
    connection.onopen = () => { if (socket === connection) window.StudyVersion?.check(); };
    connection.onmessage = event => { if (socket === connection) receive(JSON.parse(event.data)); };
    connection.onclose = event => {
        if (socket !== connection) return;
        controls(false);
        history.close();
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
window.addEventListener('roof-gesture',event=>send('gesture',{gesture:event.detail}));
window.addEventListener('roof-photo',()=>{
    if(!online || !world) return Study.notify('옥상의 3D 화면을 먼저 열어 주세요.');
    try {
        const photo=world.photograph();
        const d=Study.dialog('옥상 단체 사진',Study.el('img',{alt:'단체 사진 미리보기',src:photo,style:'max-width:100%'}),
            Study.caption('함께 찍힌 사람들의 동의를 확인하고 게시글을 작성해 주세요.'),
            Study.row(Study.el('a',{download:'rooftop.jpg',href:photo},'사진 저장'),
                Study.button('게시글 작성',()=>{
                    const key=crypto.randomUUID();
                    sessionStorage.setItem('roof.photo',JSON.stringify({key,photo,at:Date.now()}));
                    d.close();location.assign('/board/write#roof-'+key);
                })));
    } catch { Study.notify('사진을 저장할 수 없어요.'); }
});
action.addEventListener('click', interact);
el('retry').addEventListener('click', connect);
el('history-retry').addEventListener('click', history.load);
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
