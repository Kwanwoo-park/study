// Run against local assets with deterministic HTTP fixtures, without requiring an account.
const {readFileSync, mkdtempSync, rmSync} = require('node:fs');
const {tmpdir} = require('node:os');
const {join} = require('node:path');
const {createServer} = require('node:http');
const {once} = require('node:events');
const {promisify} = require('node:util');
const execFile = promisify(require('node:child_process').execFile);
const assert = require('node:assert/strict');

async function chatLinks(check) {
    const {createChatPreviews} = await import('/js/chat/previews.mjs');
    const previews = createChatPreviews({StudyClient, StudyUI}, 'r');
    const list = document.querySelector('.list-group-flush');
    const url = 'https://example.test/doc?chapter=3&mode=read#part';
    let destination, reference;
    document.addEventListener('click', e => {
        const link = e.target.closest('a');
        if (link) { e.preventDefault(); destination = link.href; }
    });
    window.chatImagePreview = {normalizeSources: () => []};
    const view = createMessageView({roomId:'r', email:'mine', previews, getReadAt:()=>null, openReference:id=>{reference=id;}});
    function draw(id, message, fields={}) {
        const row = view.createRow({id, type:'TALK', message, member:{email:'mine', name:'회원'},
            registerTime:new Date().toISOString(), ...fields});
        list.append(row);
        return row;
    }
    const row = draw('one', url);
    const bubble = row.querySelector('pre');
    const rect = bubble.getBoundingClientRect();
    const edge = document.elementFromPoint(rect.left + 6, rect.top + rect.height / 2);
    check(edge.matches('a[target="_self"][rel~="noreferrer"]'), 'same-tab link across bubble padding');
    edge.click();
    check(destination === url && bubble.textContent === url, 'open full link');
    await new Promise(done => setTimeout(done, 10));
    const card = row.querySelector('.chat-web-card');
    check(card.querySelector('strong').textContent === '공유 문서' && card.href === url, 'preview with original fragment');
    check(card.querySelector('small').textContent === 'example.test' && card.getBoundingClientRect().right <= innerWidth, 'preview domain and width');
    destination = null;
    row.querySelector('.chat-message-actions-toggle').click();
    check(row.querySelector('.chat-message-actions.open') && !destination, 'menu');
    view.closeMenus();
    const reply = draw('two', '문서 (' + url + ') 및 www.example.test.', {replyToId:'one', member:{email:'other',name:'상대'}});
    reply.querySelector('[data-chat-quote]').click();
    check(reference === 'one' && !destination, 'quote');
    const inline = reply.querySelectorAll('pre a');
    check(inline.length === 2 && inline[0].href === url && inline[1].href === 'https://www.example.test/'
        && [...inline].every(a => a.target === '_self'), 'inline links');
    const update = message => view.applyEvent({id:'one', action:'UPDATED', message});
    update('일반 글 <img src=x> javascript:alert(1)');
    check(!card.isConnected && !bubble.querySelector('a, img') && !bubble.classList.contains('chat-link-only'), 'edit to plain text');
    update('https://example.test/new');
    check(bubble.querySelector('a').href === 'https://example.test/new', 'edit to link');
    check(!draw('hidden', url, {censored:true}).querySelector('pre a'), 'censored');
    check(draw('invite', '옥상 놀이터에 초대합니다.\n/playground').querySelector('pre a').getAttribute('href') === '/playground', 'invite');
    view.applyEvent({id:'one', action:'DELETED_FOR_ALL'});
    check(!row.querySelector('a'), 'deleted link');

    list.replaceChildren();
    const visibleTimes = () => [...list.querySelectorAll('.chat-message-time')]
        .filter(time => time.getClientRects().length)
        .map(time => time.closest('.chat-message-row').dataset.messageId).join(',');
    draw('first', '첫 메시지', {registerTime:'2026-12-27T10:20:00'});
    view.refresh();
    check(visibleTimes() === 'first', 'single message timestamp');
    draw('last', '같은 분', {registerTime:'2026-12-27T10:20:59.999', member:{email:'other', name:'상대'}});
    view.refresh();
    check(visibleTimes() === 'last', 'only the last timestamp in a minute across senders');
    list.prepend(draw('older', '이전 대화', {registerTime:'2026-12-27T10:20:00'}));
    draw('next', '다음 분', {registerTime:'2026-12-27T10:21:00'});
    draw('tomorrow', '다음 날', {registerTime:'2026-12-28T10:21:00'});
    view.refresh();
    check(visibleTimes() === 'last,next,tomorrow', 'history, minute and date boundaries');
    view.applyEvent({id:'last', action:'DELETED_FOR_ALL'});
    check(visibleTimes() === 'first,next,tomorrow', 'restore timestamp after deletion');
}

function fixtures() {
    let grants=[], version=1, saved, copy;
    const meeting={id:81, title:'표적 모임', at:'2026-12-24T15:00', notes:'요약 작성', revision:0, replies:[]};
    const room={members:[{id:1,name:'민수'}],tasks:[{id:9,body:'내 배정',assignee:'민수',state:'OPEN',editable:true}],pins:[]};
    window.fetch=async (url,options={})=>{
        const target = new URL(url, location.href);
        if (target.origin !== location.origin) throw Error('unexpected external request');
        url = target.pathname + target.search;
        const headers = new Headers(options.headers);
        if (headers.get('X-Study-Client-Version') !== '99') throw Error('missing screen version');
        const body=options.body && JSON.parse(options.body);
        const reply=value=>Response.json(value, {headers:{'X-Study-Version':'99'}});
        if(url.startsWith('/api/studio/month/') && url!=='/api/studio/month/2028-02')
            return reply({month:url.slice(-7),entries:[],completed:0,posts:0,diaries:0,minutes:0});
        switch(url) {
            case '/js/core/version.js':return new Response(null,{headers:{'X-Study-Version':'99'}});
            case '/api/chat/rooms/r/link-previews?ids=one':
                return reply({result:10, list:[{id:'one', url:'https://example.test/doc?chapter=3&mode=read', title:'공유 문서'}]});
            case '/api/member/csrf':return reply({token:'write'});
            case '/api/memos/csrf':return reply({headerName:'X-XSRF-TOKEN',token:'memo'});
            case '/api/memos':
                if(headers.get('X-XSRF-TOKEN')!=='memo') throw Error('memo token');
                if(copy && copy.creationKey!==body.creationKey) throw Error('duplicate copy');
                copy=body;return reply({id:4});
            case '/api/studio/token':return reply({token:'test'});
            case '/api/organizer':return reply({today:'2028-02-29',pending:[]});
            case '/api/organizer/rooms':return reply([{roomId:'team',name:'정상 방',placement:'NORMAL'}]);
            case '/api/studio/month/2028-02':
                return reply({month:'2028-02',entries:[{day:'2028-02-29',kind:'모임',title:'윤일 모임'},
                    {day:'2028-02-29',kind:'일기',title:'윤일 기록'},
                    {day:'2028-02-01',kind:'할 일',title:'요약 제출'}],completed:0,posts:0,diaries:0,minutes:0});
            case '/api/studio/video-notes':return reply([]);
            case '/api/studio/notes':return reply([{id:3,role:'OWNER',title:'연구',grants}]);
            case '/api/studio/notes/3/share':
                if('content' in body) throw Error('draft leaked');
                if(headers.get('X-Study-CSRF')!=='write') throw Error('write token');
                grants=body.role==='REMOVE'?[]:[body];
                return Response.json({}, {headers:{'X-Study-Version':'100','X-Study-Refresh':'1'}});
            case '/api/studio/notes/3':
                if(!body) return reply({title:'연구',content:version===1?'기존':'서버 수정본',version});
                if(body.version===1) {version++;return new Response('{}',{status:409});}
                saved=body;return reply({version:3});
            case '/api/studio/rooms':return reply([{id:'team',name:'정상 방'}]);
            case '/api/studio/rooms/team':window.opened=true;return reply(room);
            case '/api/studio/rooms/team/meetings?page=0':
                window.requestedMeetings=true;
                return reply([{...meeting,id:90,title:'일반 모임'}]);
            case '/api/studio/rooms/team/meetings/81':return reply(meeting);
            case '/api/organizer/rooms/team':return reply({polls:[],messages:[]});
            case '/api/studio/rooms/team/tasks':window.assigned=body;return reply({});
            default:return new Response('{}',{status:404});
        }
    };
    const check=(value,why)=>{if(!value)throw Error(why);};
    const click=async text=>{
        const b=Array.from(document.querySelectorAll('button')).find(b=>b.textContent===text);
        check(b,'button '+text);
        await b.onclick({preventDefault(){}});
        await new Promise(done=>setTimeout(done,10));
    };
    window.addEventListener('load',async()=>{
        try {
            await new Promise(done=>setTimeout(done,30));
            if(location.hash==='#chat-links') {
                await chatLinks(check);
                const opener = document.querySelector('.tools-open');
                const drawer = document.getElementById('tools-drawer');
                const input = document.querySelector('.tools-panel input');
                check(!opener.hidden && !input.getClientRects().length, 'mobile tools collapsed');
                opener.focus();
                opener.click();
                check(drawer.matches(':modal') && drawer.contains(input), 'tools open in dialog');
                input.value = '새 모임';
                const closed = new Promise(done => drawer.addEventListener('close', done, {once: true}));
                drawer.querySelector('button').click();
                await closed;
                check(document.activeElement === opener && opener.getAttribute('aria-expanded') === 'false', 'tools focus restored');
                opener.click();
                check(drawer.querySelector('input') === input && input.value === '새 모임', 'tool draft preserved');
                drawer.close();
            } else if(location.hash==='#chat') {
                const options = document.querySelector('.room-options');
                check(options && !options.open,'reservation hidden by default');
                options.querySelector('summary').click();
                check(options.open && options.querySelector('textarea') && options.querySelector('input[type=datetime-local]'),'reservation fields');
            } else if(location.hash==='#month') {
                const pick=document.querySelector('input[type=month]');
                pick.value='2028-02';pick.onchange();
                await new Promise(done=>setTimeout(done,20));
                const leap=document.querySelector('[data-day="2028-02-29"]');
                check(leap && document.querySelectorAll('[data-day]').length===29,'leap day');
                leap.click();
                check(leap.getAttribute('aria-pressed')==='true' && document.body.innerText.includes('윤일 모임')
                    && !document.body.innerText.includes('요약 제출'),'filtered day');
                check(document.querySelector('.cal-add').getAttribute('href')==='/todo?date=2028-02-29','day passed to todo');
                check(!document.querySelector('.cal-history').open && !document.querySelector('.cal-review').open,'history collapsed');
                leap.dispatchEvent(new KeyboardEvent('keydown',{key:'ArrowLeft',bubbles:true}));
                check(document.activeElement.dataset.day==='2028-02-28','keyboard selection');
                await click('전체');
                check(document.body.innerText.includes('요약 제출') && document.body.innerText.includes('윤일 기록'),'unfiltered month');
                await click('돌아가기');
                check(document.querySelector('[aria-pressed=true]').dataset.day==='2028-02-28','return to selected day');
            } else if(location.hash==='#week') {
                const dates=()=>[...document.querySelectorAll('.cal-day time')].map(el=>el.dateTime);
                const start=dates()[0];
                check(dates().length===7 && new Date(start).getUTCDay()===1,'week starts on Monday');
                check(start==='2028-02-28' && dates()[6]==='2028-03-05' && document.body.innerText.includes('윤일 모임'),'selected week across months');
                document.querySelector('[aria-label="다음 주"]').click();
                await new Promise(done=>setTimeout(done,20));
                check(Date.parse(dates()[0])-Date.parse(start)===604800000,'next week');
            } else if(location.hash==='#notes') {
                await click('열기');
                const draft=document.querySelector('dialog textarea');
                draft.value='나의 초안';
                document.querySelector('input[type=email]').value='person@example.test';
                await click('적용');await click('해제');
                check(document.querySelectorAll('#study-update-notice').length===1,'one update notice while editing');
                const later = document.querySelector('#study-update-notice button:last-child');
                const bounds = later.getBoundingClientRect();
                const hit = document.elementFromPoint(bounds.left + bounds.width/2, bounds.top + bounds.height/2);
                check(hit === later, 'update notice is interactive in a modal dialog');
                hit.click();
                check(!document.querySelector('#study-update-notice'), 'update notice dismissed');
                check(draft.isConnected && draft.value==='나의 초안' && !saved,'sharing changed draft');
                await click('변경사항 저장');
                check(document.body.innerText.includes('서버 수정본') && draft.value==='나의 초안','conflict');
                await click('새 메모로 보관');
                check(copy.content==='나의 초안' && copy.creationKey && draft.isConnected && !saved,'private copy');
                await click('내 입력을 유지하고 병합');await click('변경사항 저장');
                check(saved.version===2 && saved.content==='나의 초안','retry');
            } else if (location.search.includes('expired')) {
                check(!window.opened && document.body.innerText.includes('참여하고 있지'),'wrong room');
            } else if (location.search.includes('meeting')) {
                check(document.activeElement.innerText.includes('표적 모임') && document.activeElement.matches('.studio-target'),'meeting focus');
                check(document.querySelector('details.studio-target').open && !document.querySelector('.meeting-item:not(.studio-target)').open,'only linked meeting opened');
                check(!document.body.innerText.includes('방장 공지'),'management is separate');
                await click('공동 회의록');
                document.querySelector('dialog textarea').select();
                await click('선택한 문장 배정');await click('배정');
                check(window.assigned.body==='요약 작성' && assigned.meetingId===81 && assigned.key,'task selection');
            } else if (location.search.includes('manage')) {
                check(document.body.innerText.includes('방장 공지') && !window.requestedMeetings,'management only');
            } else {
                check(document.activeElement.innerText.includes('내 배정') && document.activeElement.matches('.studio-target'),'task focus');
                check(!window.requestedMeetings && !document.body.innerText.includes('고정한 메시지'),'tasks only');
                check(document.querySelector('details.task-item').open === location.search.includes('task='),'task actions match deep link');
            }
            document.body.textContent='WORKSPACE_OK';
        } catch(error) { document.body.textContent='FAILED '+error.message+' '+document.body.innerText; }
    });
}
// Load actual module URLs over loopback so Chromium resolves the same imports as /studio.
function fixtureServer() {
    const resources = join(__dirname, '../../main/resources');
    const read = file => readFileSync(join(resources, file), 'utf8');
    const page = markup => '<!doctype html><meta charset="utf-8"><body><script>('
        + fixtures.toString() + ')()</script>' + markup;
    const scripts = html => html.match(/<script\b[^>]*\bsrc="\/js\/[^"]+"[^>]*><\/script>/g).join('\n');
    const core = read('templates/fragments/common.html').match(/th:fragment="clientScripts">([\s\S]*?)<\/th:block>/)[1]
        .replaceAll('@studyVersion@','99');
    const {withEditorScripts} = require('../js/template-fixture.cjs');
    const studio = page('<main id="workspace"></main>' + scripts(core) + scripts(withEditorScripts(read('templates/studio/index.html'))));
    const chat = page(scripts(core) + '<style>' + read('static/css/chat/chat.css') + '</style>'
        + '<button class="tools-open" hidden></button><aside class="tools-side"><div class="tools-panel"><input></div></aside>'
        + '<dialog id="tools-drawer"><button data-tools-dismiss></button></dialog><script src="/js/common/page-tools.js"></script>'
        + '<ul class="list-group-flush"></ul><button id="chat-reply-cancel"></button><script>' + chatLinks.toString() + '</script>'
        + '<script src="/js/chat/quotes.js"></script><script src="/js/chat/message-view.js"></script>');
    return createServer((request, response) => {
        const path = request.url.split('?')[0];
        if (path === '/studio' || path === '/chat') {
            response.writeHead(200, {'Content-Type': 'text/html; charset=utf-8'});
            return response.end(path === '/studio' ? studio : chat);
        }
        if (/^\/js\/(?:[\w-]+\/)*[\w-]+\.m?js$/.test(path)) {
            try {
                const source = read('static' + path);
                response.writeHead(200, {'Content-Type': 'text/javascript; charset=utf-8'});
                return response.end(source);
            } catch (error) {
                if (error.code !== 'ENOENT') throw error;
            }
        }
        response.writeHead(404).end();
    });
}

async function run() {
    const server = fixtureServer();
    const dir = mkdtempSync(join(tmpdir(), 'study-browser-'));
    const chrome=process.env.CHROME_BIN || (process.platform==='darwin'?
        '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome':'google-chrome');
    try {
        server.listen(0, '127.0.0.1');
        await once(server, 'listening');
        const origin = 'http://127.0.0.1:' + server.address().port;
        const routes = ['#chat-links', '#month', '?date=2028-02-29#week', '#notes',
            '?room=team&section=manage#rooms', '?room=team&section=tasks#rooms', '?room=expired#rooms',
            '?room=team&meeting=81#rooms', '?room=team&task=9#rooms', '?room=team#chat'];
        for (const route of routes) {
            const path = route === '#chat-links' ? '/chat' : '/studio';
            const {stdout} = await execFile(chrome, ['--headless','--no-first-run','--disable-background-networking',
                '--disable-extensions','--disable-sync','--user-data-dir='+join(dir,'profile'),'--window-size=390,844',
                '--virtual-time-budget=1500','--dump-dom',origin + path + route], {encoding:'utf8',timeout:30000});
            assert.match(stdout, /<body>WORKSPACE_OK<\/body>/, route + ' ' + stdout.slice(-450));
            console.log('PASS '+route);
        }
    } finally {
        server.close();
        rmSync(dir, {recursive:true,force:true,maxRetries:3});
    }
}

if (require.main === module) run().catch(error => {
    console.error(error);
    process.exitCode = 1;
});
