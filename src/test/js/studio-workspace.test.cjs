const {test} = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const {join} = require('node:path');
const vm = require('node:vm');

const scripts = ['common/calendar', 'studio/kit', 'common/blocks', 'studio/organizer', 'studio/activity', 'board/payment', 'studio/template-store', 'studio/projects', 'studio/work'].map(name =>
    readFileSync(join(__dirname, '../../main/resources/static/js', name + '.js'), 'utf8'));
const settle = () => new Promise(setImmediate);

class Element extends EventTarget {
    children = [];
    dataset = {};
    classList = {add: value => { this.className = value; }};
    isConnected = true;
    focus() {}
    showModal() { this.open = true; }
    close() { this.open = false; }
    setRangeText(value, start, end) { this.value=this.value.slice(0,start)+value+this.value.slice(end); }
    value = '';
    selectedIndex = 0;
    constructor(tag) { super(); this.tag = tag; }
    setAttribute(name, value) { this[name] = String(value); }
    removeAttribute(name) { delete this[name]; }
    append(...nodes) {
        this.children.push(...nodes);
        if (this.tag==='textarea') this.value=this.textContent;
    }
    replaceChildren(...nodes) { this.children = nodes; }
    get textContent() { return this.children.map(n => n.textContent ?? n).join(''); }
    set textContent(value) { this.replaceChildren(value); }
    contains() { return false; }
    querySelector() { return null; }
    all() { return [this, ...this.children.flatMap(n => n instanceof Element ? n.all() : [])]; }
}

function workspace(hash, search, respond, admin = false) {
    const root = new Element('main');
    const nav = ['today', 'month', 'tasks', 'projects', 'rooms', 'folders', 'quiet'].map(key =>
        Object.assign(new Element('a'), {hash: '#' + key}));
    const requests = [];
    const location = {hash, search, replace: url => location.redirect = url};
    const records = new Element("div");
    const document = {
        body:new Element('body'),
        getElementById: () => null,
        querySelector: selector => ({'#workspace': root, '#month-records': records, '[data-admin-console]': admin})[selector],
        querySelectorAll: () => nav,
        createElement: tag => new Element(tag)
    };
    const context = vm.createContext({
        location, document, URLSearchParams, clearInterval, clearTimeout, setTimeout, Event, FormData, crypto: require("node:crypto"),
        async fetch(url, options) {
            requests.push(url);
            const result=await respond(url, options);
            return result instanceof Response ? result : Response.json(result);
        }
    });
    context.window = context;
    context.addEventListener = (event, fn) => { context[event] = fn; };
    scripts.forEach(script => vm.runInContext(script, context));
    return {
        root, requests, records, location, blocks:context.StudyBlocks, body:document.body,
        setConfirm(handler) { context.confirm = handler; },
        current: () => nav.filter(a => a['aria-current']).map(a => a.hash),
        selected: () => root.all().find(a => a['aria-current'] === 'page')?.href,
        go(next) { location.hash = next; return context.hashchange(); }
    };
}

test('monthly and weekly views keep the selected date across a month boundary', async () => {
    const page = workspace('#month', '?date=2028-02-28', url => ({month: url.slice(-7), entries: []}));
    await settle();
    page.root.all().find(n => n.dataset.day === '2028-02-29').onclick();
    await page.go('#week');
    assert.deepEqual(page.current(), ['#month']);
    assert.equal(page.selected(), '#week');
    assert.deepEqual(page.requests.slice(-2), ['/api/studio/month/2028-02', '/api/studio/month/2028-03']);
    await page.go('#month');
    assert.equal(page.root.all().find(n => n['aria-pressed'] === 'true').dataset.day, '2028-02-29');
});

test('one period opens on each covered day and appears once in week and month overviews', async () => {
    const period = {kind:'할 일', title:'자료 준비', link:'/todo?task=7', startDate:'2028-02-27', endDate:'2028-03-02'};
    const dates = ['2028-02-27', '2028-02-28', '2028-02-29', '2028-03-01', '2028-03-02'];
    const page = workspace('#month', '?date=2028-03-01', url => ({
        month:url.slice(-7), entries:dates.filter(d => d.startsWith(url.slice(-7))).map(day => ({day, ...period}))
    }));
    await settle();
    const links = () => page.root.all().filter(e => e.href === period.link);
    const pick = day => page.root.all().find(e => e.dataset.day === day).onclick();
    assert.equal(links().length, 1);
    assert.match(links()[0].textContent, /2028-02-27 ~ 2028-03-02/);
    assert.deepEqual(page.root.all().filter(e => e.dataset.inPeriod === 'true').map(e => e.dataset.day), dates.slice(-2));
    pick('2028-03-03');
    assert.equal(links().length, 0);
    pick('2028-03-02');
    assert.equal(links().length, 1);
    page.root.all().find(e => e['aria-label'] === '한 달 전체 보기').onclick();
    assert.equal(links().length, 1);
    await page.go('#week');
    assert.equal(links().length, 1);
    assert.match(page.root.textContent, /기간 일정/);
});

test('archive filters locally, removes the selected bookmark and groups memo trash under notes', async () => {
    const posts = [{id: 1, folder: '공부', text: '강의', thumbnailUrl:'/img/first.webp'}, {id: 2, folder: '', text: '여행'}];
    const page = workspace('#folders', '', (url, options) => {
        if (url === '/api/organizer/bookmarks') return posts;
        if (url === '/api/board/bookmarks/2' && options.method === 'DELETE') {
            posts.pop();
            return {saved: false};
        }
        if (url === '/api/organizer') return {trash: []};
        return [];
    });
    await settle();
    assert.deepEqual(page.root.all().filter(n => n.tag === 'img').map(img => img.src), ['/img/first.webp']);
    assert.ok(page.root.all().some(n => n.href === '/collection'));
    const filter = page.root.all().find(n => n['aria-label'] === '저장 폴더');
    filter.value = '1';
    filter.onchange();
    assert.doesNotMatch(page.root.textContent, /강의/);
    assert.match(page.root.textContent, /여행/);
    assert.deepEqual(page.requests, ['/api/organizer/bookmarks']);
    await page.root.all().find(n => n.textContent === '저장 취소').onclick({preventDefault() {}});
    assert.match(page.root.textContent, /강의/);
    assert.doesNotMatch(page.root.textContent, /여행/);
    for (const tab of ['#saved', '#posts', '#notes', '#trash']) {
        await page.go(tab);
        assert.deepEqual(page.current(), ['#folders']);
        assert.equal(page.selected(), tab === '#trash' ? '#notes' : tab);
    }
    assert.match(page.root.textContent, /휴지통이 비어/);
});

test('room settings keep the selected room and embedded mode, and show only its reservations', async () => {
    const page = workspace('#chat', '?room=team&embedded=1', url => ({
        '/api/organizer/rooms': [{roomId: 'team', name: '팀', placement: 'NORMAL'}],
        '/api/organizer': {pending: [{roomId: 'team', body: '팀 회의'}, {roomId: 'other', body: '다른 예약'}]},
        '/api/organizer/rooms/team': {messages: []}
    })[url]);
    await settle();
    assert.deepEqual(page.current(), ['#rooms']);
    assert.match(page.root.textContent, /팀 회의/);
    assert.doesNotMatch(page.root.textContent, /다른 예약/);
    assert.equal(page.root.all().find(n => n.textContent === '약속').href, '/studio?room=team&embedded=1&section=meetings#rooms');
    assert.equal(page.selected(), '/studio?room=team&embedded=1#chat');
});

test('a slow archive response cannot replace the newly selected view', async () => {
    const slow = Promise.withResolvers();
    const page = workspace('#folders', '', url => url.endsWith('/bookmarks') ? slow.promise : {quiet: {}});
    await page.go('#quiet');
    slow.resolve([{id: 3, text: '느린 결과'}]);
    await settle();
    assert.deepEqual(page.current(), ['#quiet']);
    assert.match(page.root.textContent, /방해 금지/);
    assert.doesNotMatch(page.root.textContent, /느린 결과/);
});

test('an admin opening a legacy trace goes directly to the console without loading studio data', () => {
    const page = workspace('#ops', '?trace=example-id&embedded=1', assert.fail, true);
    assert.equal(page.location.redirect, '/admin/operations?trace=example-id');
    assert.deepEqual(page.requests, []);
});

test('monthly review opens before the calendar and keeps its record links in the month view only', async () => {
    const page = workspace('#month', '?date=2028-02-26&review=1', url => ({month: url.slice(-7), entries: []}));
    await settle();
    assert.equal(page.records.hidden, false);
    assert.equal(page.root.children[1].tag, 'details');
    assert.equal(page.root.children[1].open, true);
    await page.go('#week');
    assert.equal(page.records.hidden, true);
});

test('old workspace URLs resolve to the integrated pages without an extra history entry', () => {
    for (const [tab, target] of Object.entries({tasks:'/todo',focus:'/todo#focus',collection:'/collection',reports:'/bug-report#history'})) {
        const page = workspace('#' + tab, '', () => assert.fail('unexpected request'));
        assert.equal(page.location.redirect, target);
    }
});

function tasks(hash, respond) {
    const location = {hash};
    const personal = new Element('div');
    const tools = new Element('section');
    const tabs = ['#personal', '#group', '#focus'].map(hash => Object.assign(new Element('a'), {hash}));
    const document = {
        querySelectorAll: () => tabs,
        getElementById: id => ({'personal-tasks':personal, 'task-tools':tools})[id],
        createElement: tag => new Element(tag)
    };
    const context = vm.createContext({
        location, document, URLSearchParams, clearInterval, clearTimeout, setTimeout, Event, FormData, crypto: require("node:crypto"),
        fetch: async (url, options) => Response.json(await respond(url, options))
    });
    context.window = context;
    context.addEventListener = (event, fn) => { context[event] = fn; };
    vm.runInContext(scripts[1], context);
    vm.runInContext(readFileSync(join(__dirname, '../../main/resources/static/js/todo/workspace.js'), 'utf8'), context);
    return {
        personal, tools, location,
        current: () => tabs.find(t => t['aria-current'])?.hash,
        go(next) { location.hash = next; return context.hashchange(); }
    };
}

test('assigned work links to its own room, while the timer offers both types of task', async () => {
    const targets = [
        {kind:'TODO', id:3, minutes:10, title:'개인 자료'},
        {kind:'TASK', id:3, minutes:5, title:'공동 작업', room:'team_a'}
    ];
    const requests = [];
    const page = tasks('#group', (url, options) => {
        requests.push([url, options.method]);
        if (url.endsWith('/targets')) return targets;
        if (url.endsWith('/token')) return {token:'test'};
        return {remaining:0, today:15, week:15};
    });
    await settle();
    assert.equal(page.current(), '#group');
    assert.equal(page.personal.hidden, true);
    assert.doesNotMatch(page.tools.textContent, /개인 자료/);
    const assigned = page.tools.all().find(n => n.textContent === '공동 작업');
    assert.equal(assigned.href, '/studio?room=team_a&task=3#rooms');
    await page.tools.all().find(n => n.textContent === '25분 집중').onclick({preventDefault() {}});
    assert.deepEqual(requests.at(-1), ['/api/studio/focus/target?minutes=25&kind=TASK&id=3', 'POST']);
    assert.equal(page.location.hash, 'focus');
    await page.go('#focus');
    assert.equal(page.current(), '#focus');
    assert.deepEqual(page.tools.all().filter(n => n.tag === 'option').map(n => n.value), ['', 'TODO-3', 'TASK-3']);
    assert.match(page.tools.textContent, /25:00/);
    await page.go('#personal');
    assert.equal(page.personal.hidden, false);
    assert.equal(page.tools.hidden, true);
    assert.equal(page.tools.textContent, '');
});

test('a late focus response cannot start a timer after leaving the tab', async () => {
    const slow = Promise.withResolvers();
    const page = tasks('#focus', url => url.endsWith('/targets') ? [] : slow.promise);
    await page.go('#group');
    slow.resolve({remaining:4000});
    await settle();
    assert.equal(page.current(), '#group');
    assert.match(page.tools.textContent, /배정된 그룹 할 일이 없습니다/);
});

function studioPanel(name, elements, respond) {
    const requests = [];
    const document = Object.assign(new EventTarget(), {
        querySelector: selector => elements[selector],
        querySelectorAll: () => [],
        getElementById: id => elements[id],
        createElement: tag => new Element(tag)
    });
    const context = vm.createContext({
        document, location: {search:''}, URLSearchParams, AbortController, performance,
        addEventListener() {}, setInterval() {},
        async fetch(url) {
            requests.push(url);
            return Response.json(respond(url));
        }
    });
    context.window = context;
    vm.runInContext(scripts[1], context);
    vm.runInContext(readFileSync(join(__dirname, '../../main/resources/static/js/studio', name + '.js'), 'utf8'), context);
    return {requests, context};
}

test('recommendations keep playback, scene notes and sharing with a compact library', async () => {
    const screen = new Element('section');
    screen.dataset.videoId = '9';
    const catalog = new Element('div');
    const actions = new Element('section');
    const {requests, context} = studioPanel('videos', {
        '.video-screen[data-video-id]':screen, '#video-discover':catalog, 'video-social':actions
    }, url => url.endsWith('/categories') ? ['과학'] : [{id:9, elapsed:37, finished:false}]);
    let position = 0;
    context.studyVideo.attach({seek(seconds) { position = seconds; }});
    await settle();
    assert.equal(position, 37);
    const order = catalog.all().find(n => n['aria-label'] === '정렬');
    assert.deepEqual(order.children.map(n => n.value), ['latest', 'resume', 'history']);
    assert.match(actions.textContent, /이 장면 기록.*채팅 공유/);
    assert.doesNotMatch(actions.textContent, /좋아요|댓글|재생목록/);
    assert.deepEqual(requests, ['/api/studio/videos/categories', '/api/studio/videos?ids=9']);
});

test('the roof keeps photo controls, spectating and owned decorations without the old games or shop', async () => {
    const open = new Element('button');
    const panel = new Element('div');
    panel.hidden = true;
    const profile = {
        level:2, badge:'', titles:[], visits:[], tiles:'0000',
        quests:['연습', '친구', '협동 보스', '출석'].map(name => ({name, ready:true})),
        shop:['장식', '가', '나', '다', '분수'].map((icon, i) => ({icon, owned:i === 0 || i === 4}))
    };
    const {requests} = studioPanel('roof', {'roof-more':open, 'roof-extra':panel},
        url => url.endsWith('/guests') ? [] : profile);
    open.onclick();
    await settle();
    assert.match(panel.textContent, /관전.*단체 사진.*출석.*장식 착용/);
    assert.doesNotMatch(panel.textContent, /낚시|도감|보스|시즌|상점|코인/);
    await panel.all().find(n => n.textContent === '내 정원').onclick({preventDefault() {}});
    await settle();
    const props = panel.all().find(n => n['aria-label'] === '배치할 소품');
    assert.deepEqual(props.children.map(n => n.value), ['0', '4']);
    assert.deepEqual(requests, ['/api/studio/roof', '/api/studio/roof', '/api/studio/roof/guests']);
});

test('project detail groups existing tasks and only submits the intended transition', async () => {
    const card = {id:5, taskId:8, editable:true, body:'초안 작성', state:'OPEN', assignee:'나', due:'2027-02-10', revision:4};
    const project = {id:3, title:'회고 모임', body:'# 계획', cards:[card], links:[], people:[{id:4,name:'나'}], room:'team'};
    const changes = [];
    const page = workspace('#projects/3','', (url,options)=>{
        if (url==='/api/studio/token') return {token:'csrf'};
        if (url==='/api/studio/projects/3/cards/5') {
            changes.push([options.method,options.headers['X-XSRF-TOKEN'],JSON.parse(options.body)]);
            card.state='DOING';
            return null;
        }
        assert.equal(url,'/api/studio/projects/3');
        return project;
    });
    await settle();
    assert.deepEqual(page.current(),['#projects']);
    assert.equal(page.selected(),'#projects');
    const lane = key=>page.root.all().find(n=>n['data-state']===key);
    assert.match(lane('OPEN').textContent,/초안 작성/);
    assert.equal(lane('OPEN').all().find(n=>n.tag==='a').href,'/studio?room=team&task=8#rooms');
    const picker = lane('OPEN').all().find(n=>n.tag==='select');
    picker.value='DOING';
    await picker.onchange();
    assert.deepEqual(changes,[['PUT','csrf',{state:'DOING',from:'OPEN',revision:4}]]);
    assert.match(lane('DOING').textContent,/초안 작성/);
    assert.doesNotMatch(lane('OPEN').textContent,/초안 작성/);
});

test('shared template preview and clone use the link key, never the author or raw content', async () => {
    const key='12345678-abcd-4123-8456-aabbccddeeff';
    let request;
    const page=workspace('#templates/'+key,'',(url,options)=>{
        if (url==='/api/studio/templates/shared/'+key) return {title:'면접',body:'- [x] 소개 @+1'};
        if (url==='/api/studio/token') return {token:'csrf'};
        assert.equal(url,'/api/studio/projects');
        request=JSON.parse(options.body);
        return 28;
    });
    await settle();
    assert.equal(page.selected(),'#templates');
    assert.match(page.root.textContent,/면접/);
    await page.root.all().find(n=>n.textContent==='내 프로젝트로 복제').onclick({preventDefault() {}});
    assert.equal(request.shareKey,key);
    assert.match(request.key,/^[\da-f-]{36}$/);
    assert.match(request.start,/^\d{4}-\d\d-\d\d$/);
    assert.deepEqual(Object.keys(request).sort(),['key','shareKey','start']);
    assert.equal(page.location.hash,'projects/28');
    await page.go('#templates/../admin');
    assert.match(page.root.textContent,/잘못된 링크/);
    assert.equal(page.requests.length,3);
});

test('block parsing preserves code, tables and plain HTML and only builds safe links', async () => {
    const page=workspace('#projects','',()=>[]);
    await settle();
    const source='# 제목\n- [x] 완료\n```\n- [ ] 코드\n```\n| A | B |\n| --- | --- |\n| 1 | 2 |\n<script>bad</script>\n[위험](javascript:alert(1))\n![사진](https://example.test/photo)\n[게시글] /board/view?id=7';
    const parsed=page.blocks.parse(source);
    assert.equal(parsed.map(b=>b.raw).join('\n'),source);
    assert.equal(parsed.filter(b=>b.kind==='check').length,1);
    assert.equal(parsed.filter(b=>b.kind==='table').length,1);
    const node=page.blocks.render(source);
    assert.deepEqual(node.all().filter(n=>n.tag==='a').map(n=>n.href),['https://example.test/photo','/board/view?id=7']);
    assert.equal(node.all().some(n=>n.tag==='img'||n.tag==='script'),false);
    assert.match(node.textContent,/<script>bad/);
    assert.match(node.textContent,/javascript:/);
});

test('block insertion wraps a selection and keeps literal replacement characters intact', async()=>{
    const page=workspace('#projects','',()=>[]);
    await settle();
    assert.equal(page.blocks.snippet('체크리스트','준비\n확인'),'- [ ] 준비\n- [ ] 확인');
    assert.equal(page.blocks.snippet('할 일','$& 문장'),'- [ ] $& 문장 @+0');
    assert.equal(page.blocks.snippet('코드','- [ ] 코드'),'```\n- [ ] 코드\n```');
    const huge=page.blocks.render('# 제목\n'.repeat(501));
    assert.equal(huge.all().length,1);
});

test('project shows existing personal resources and does not allow moving read-only cards', async()=>{
    const page=workspace('#projects/5','',()=>({
        id:5,title:'읽기',body:'내용',people:[],room:null,
        cards:[{id:1,taskId:9,state:'DONE',editable:false,body:'정리',assignee:'회원'}],
        links:[{kind:'MEMO',sourceId:7,title:'메모'},{kind:'BOARD',sourceId:8,title:'글'}]
    }));
    await settle();
    const nodes=page.root.all();
    assert.equal(nodes.find(n=>n.tag==='select' && n['aria-label']==='상태 변경 · 정리').disabled,true);
    assert.ok(nodes.some(n=>n.href==='/todo?task=9'));
    assert.ok(nodes.some(n=>n.href==='/memos?memoId=7'));
    assert.ok(nodes.some(n=>n.href==='/board/view?id=8'));
    assert.equal(page.requests.length,1);
});

test('preview editing, checks and movement update the original textarea once on apply', async()=>{
    const page=workspace('#projects','',()=>[]);
    await settle();
    const input=new Element('textarea');
    const before='# 월요일\n- [ ] 업무\n본문';
    input.value=before;
    let updates=0;
    input.addEventListener('input',()=>updates++);
    const tools=page.blocks.tools(input,'memo');
    const click=(root,label)=>root.all().find(n=>n.tag==='button' && n.textContent===label).onclick({preventDefault(){}});
    await click(tools,'미리보기 · 체크');
    const preview=page.body.children.at(-1);
    const checkbox=preview.all().find(n=>n.type==='checkbox');
    checkbox.checked=true;
    checkbox.dispatchEvent(new Event('change'));
    await click(preview,'편집');
    const editor=page.body.children.at(-1);
    editor.all().find(n=>n.tag==='textarea').value='# 화요일';
    await click(editor,'확인');
    await click(preview,'아래');
    assert.equal(input.value,before);
    await click(preview,'적용');
    assert.equal(input.value,'- [x] 업무\n# 화요일\n본문');
    assert.equal(updates,1);
});

const exampleCode='38ca8765-601d-4fe8-becd-8d7467bbf311';

test('posts can attach only live invitation links owned by the author', async()=>{
    const link='/studio#challenges/'+exampleCode;
    const page=workspace('#projects','',url=>url==='/api/studio/challenges'?[
        {code:exampleCode,title:'걷기',owner:true,scope:'LINK',ended:false},
        {title:'개인',owner:true,scope:'PRIVATE'},
        {title:'채팅방',owner:true,scope:'ROOM'},
        {title:'타인',owner:false,scope:'LINK'},
        {title:'종료',owner:true,scope:'LINK',ended:true}
    ]:[]);
    await settle();
    const input=new Element('textarea');
    input.selectionStart=input.selectionEnd=0;
    const tools=page.blocks.tools(input,'post');
    const click=(root,label)=>root.all().find(n=>n.tag==='button' && n.textContent===label).onclick({preventDefault(){}});
    await click(tools,'챌린지 첨부');
    await settle();
    const popup=page.body.children.at(-1);
    assert.doesNotMatch(popup.textContent,/개인|채팅방|타인|종료/);
    await click(popup,'걷기');
    assert.equal(input.value,'[챌린지] '+link+'\n');
    const view=page.blocks.render(input.value+'[챌린지] '+link+'/extra\n[챌린지] https://example.com'+link);
    assert.deepEqual(view.all().filter(n=>n.tag==='a').map(n=>n.href),[link]);
});

test('a locked template cannot render the body or reach clone and account data is loaded only on demand', async()=>{
    const path='/api/studio/templates/shared/'+exampleCode;
    const page=workspace('#templates/'+exampleCode,'',url=>{
        assert.equal(url,path);
        return {title:'운동 기록',preview:'한 줄 소개',price:2500,seller:'회원',locked:true,body:'비밀 원문'};
    });
    await settle();
    assert.deepEqual(page.requests,[path]);
    assert.match(page.root.textContent,/2,500원 구매하기/);
    assert.match(page.root.textContent,/한 줄 소개/);
    assert.doesNotMatch(page.root.textContent,/비밀 원문|내 프로젝트로 복제/);
});

test('a template checkout uses the chosen account only after confirmation and unlocks the purchase', async()=>{
    const path='/api/studio/templates/shared/'+exampleCode;
    const charges=[];
    const page=workspace('#templates/'+exampleCode,'',(url,options)=>{
        if (url==='/api/board/purchase') return {accounts:[
            {account:'00001111',amount:300,name:'첫 번째'}, {account:'00002222',amount:4000,name:'두 번째'}
        ]};
        if (url==='/api/studio/token') return {token:'checkout'};
        if (url===path+'/purchase') {
            charges.push([options.method,options.headers['X-XSRF-TOKEN'],JSON.parse(options.body)]);
            return {transactionId:1};
        }
        assert.equal(url,path);
        return charges.length?{title:'계획',body:'본문',purchased:true}:
            {title:'계획',price:2500,preview:'한 줄 소개',locked:true,seller:'작가'};
    });
    await settle();
    const click=button=>button.onclick({preventDefault(){}});
    await click(page.root.all().find(n=>n.tag==='button' && n.textContent==='2,500원 구매하기'));
    await settle();
    const popup=page.body.children.at(-1);
    const pay=popup.all().find(n=>n.tag==='button' && n.textContent==='2,500원 결제');
    assert.equal(pay.disabled,true);
    assert.match(popup.textContent,/2,200원 부족/);
    const select=popup.all().find(n=>n.tag==='select');
    select.selectedIndex=1;
    select.onchange();
    assert.equal(pay.disabled,false);
    assert.match(popup.textContent,/결제 후 잔액 1,500원/);
    assert.doesNotMatch(popup.textContent,/00002222/);
    let question;
    page.setConfirm(message=>{ question=message; return false; });
    await click(pay);
    assert.match(question,/끝자리 2222.*2,500원/);
    assert.deepEqual(charges,[]);
    page.setConfirm(()=>true);
    await click(pay);
    assert.deepEqual(charges,[['POST','checkout',{account:'00002222',expectedPrice:2500}]]);
    assert.equal(popup.open,false);
    assert.match(page.root.textContent,/구매한 버전.*본문.*내 프로젝트로 복제/);
});

test('store history links a purchased edition after a seller stops listing it', async()=>{
    const page=workspace('#store','',url=>{
        if (url==='/api/studio/templates/store?page=0&q=') return [];
        assert.equal(url,'/api/studio/templates/orders?page=0&sales=false');
        return [{title:'구매본',key:exampleCode,transactionId:12,boughtAt:'2026-12-24T09:42:00',price:2500}];
    });
    await settle();
    assert.deepEqual(page.current(),['#projects']);
    await page.root.all().find(n=>n.textContent==='구매 내역').onclick({preventDefault(){}});
    assert.ok(page.root.all().some(n=>n.href==='#templates/'+exampleCode));
    assert.match(page.root.textContent,/거래번호 12/);
});

test('activity map includes every day, aligns the leap day and never loads individual dates', async()=>{
    const page=workspace('#activity','',()=>({start:'2024-01-01',today:'2024-12-30',activeDays:1,total:5,
        streak:{current:0,longest:1},days:[{date:'2024-02-29',count:5,checks:2,posts:1,focus:1,tasks:1}]}));
    await settle();
    const cells=page.root.all().filter(n=>n.tag==='button'&&n['data-level']!=null);
    assert.equal(cells.length,365);
    assert.deepEqual(page.requests,['/api/studio/activity']);
    const leap=cells.find(n=>n.title.startsWith('2024-02-29'));
    assert.equal(leap['data-level'],'4');
    assert.equal(leap.style,'grid-area:4 / 9');
    leap.dispatchEvent(new Event('focus'));
    assert.match(page.root.textContent,/2024-02-29 · 인증 2 · 할 일 1/);
    assert.deepEqual(page.current(),['#today']);
});

test('challenge invite needs an explicit join and today check uses a single day-independent PUT', async()=>{
    let joined=false, checked=false;
    const actions=[];
    const page=workspace('#challenges/'+exampleCode,'',(url,options)=>{
        if (url==='/api/studio/token') return {token:'csrf'};
        const path='/api/studio/challenges/'+exampleCode;
        if (options.method==='PUT') {
            const payload=JSON.parse(options.body);
            actions.push([url.slice(path.length),payload]);
            if (url.endsWith('/participation')) joined=payload.join;
            if (url.endsWith('/today')) checked=payload.done;
            return null;
        }
        assert.equal(url,path);
        return {challenge:{scope:'LINK',title:'공부',joined,starts:'2027-01-01',ends:'2027-01-07',days:7,
            canCheck:joined,today:checked},today:'2027-01-01',streak:{current:0,longest:0},people:[{name:'비공개',count:1,streak:1}],
            history:checked?[{day:'2027-01-01',note:'완료'}]:[]};
    });
    await settle();
    const click=async label=>page.root.all().find(n=>n.tag==='button' && n.textContent===label).onclick({preventDefault(){}});
    assert.doesNotMatch(page.root.textContent,/비공개|인증하기/);
    await click('참여하기');
    await click('인증하기');
    assert.match(page.root.textContent,/오늘 인증 완료/);
    await click('인증 취소');
    assert.deepEqual(actions,[['/participation',{join:true}],['/today',{done:true,note:'',boardId:null}],['/today',{done:false}]]);
});

test('profile settings only preselect pins returned by the access-controlled profile', async()=>{
    const page=workspace('#profile','',url=>url.endsWith('/options')?
        {boards:[],projects:[{key:'5',title:'여행'}],templates:[],challenges:[]}:
        {own:true,showActivity:false,intro:'안녕하세요',goal:'도전',project:{key:'5',title:'여행',completed:3,total:4},revision:1});
    await settle();
    assert.equal(page.selected(),'#profile');
    assert.equal(page.root.all().filter(n=>n.tag==='select').length,4);
    assert.match(page.root.textContent,/3 \/ 4 완료/);
    assert.ok(page.root.all().some(n=>n.href==='/studio#projects/5'));
    assert.ok(!page.root.all().some(n=>n.className==='activity-grid'));
});

test('block duplication and drag support undo and redo with an expandable table of contents',async()=>{
    const page=workspace('#projects','',()=>[]);
    await settle();
    const input=new Element('textarea');
    input.value='# 첫째\n한 줄\n# 둘째';
    const find=(root,label)=>root.all().find(n=>n.tag==='button'&&n.textContent===label);
    const click=(root,label)=>find(root,label).onclick({preventDefault(){}});
    const toolbar=page.blocks.tools(input,'memo');
    await click(toolbar,'미리보기 · 체크');
    const preview=page.body.children.at(-1);
    const entries=()=>preview.all().filter(n=>n.className==='block-entry');
    await click(entries()[1],'복제');
    assert.equal(entries().length,4);
    await click(preview,'실행 취소');
    assert.equal(entries().length,3);
    assert.equal(find(preview,'실행 취소').disabled,true);
    await click(preview,'다시 실행');
    assert.equal(find(preview,'다시 실행').disabled,true);
    entries()[2].ondragstart({dataTransfer:{setData(){}}});
    entries()[3].ondrop({preventDefault(){}});
    await click(preview,'적용');
    assert.equal(input.value,'# 첫째\n한 줄\n# 둘째\n한 줄');
    const applied=input.value;
    input.value+='\n입력';
    input.dispatchEvent(new Event('input'));
    await click(toolbar,'실행 취소');
    assert.equal(input.value,applied);
    await click(toolbar,'실행 취소');
    assert.equal(input.value,'# 첫째\n한 줄\n# 둘째');
    await click(toolbar,'다시 실행');
    assert.equal(input.value,applied);
    const view=page.blocks.render(input.value);
    assert.equal(view.all().filter(n=>n.className==='block-section').length,2);
    assert.match(view.children[0].textContent,/목차.*첫째.*둘째/);
});

test('paused and refunded offers show the preview without allowing payment or cloning', async()=>{
    for(const [flag,message] of [['paused',/일시정지/],['refunded',/환불한 버전/]]) {
        const page=workspace('#templates/'+exampleCode,'',()=>({
            title:'여행',preview:'일주일 준비',price:1500,locked:true,body:'숨긴 원문',
            [flag]:true,tasks:4,days:7,noteLines:2
        }));
        await settle();
        assert.match(page.root.textContent,message);
        assert.match(page.root.textContent,/할 일 4개 · 메모 2줄.*7일/);
        assert.doesNotMatch(page.root.textContent,/숨긴 원문|구매하기|내 프로젝트로 복제/);
        assert.deepEqual(page.requests,['/api/studio/templates/shared/'+exampleCode]);
    }
});

test('a room moderator can end a challenge before joining without seeing check details',async()=>{
    const page=workspace('#challenges/'+exampleCode,'',()=>({
        challenge:{title:'모임',scope:'ROOM',joined:false,owner:false,canClose:true,weekdays:'15'},
        history:[],people:[{name:'참여자',note:'비공개 한 줄'}]
    }));
    await settle();
    assert.match(page.root.textContent,/인증 요일 · 월 금/);
    assert.match(page.root.textContent,/챌린지 종료/);
    assert.doesNotMatch(page.root.textContent,/비공개 한 줄|인증하기|초대 링크 재발급/);
});

test('activity details load only after choosing a day and respect the current category',async()=>{
    const page=workspace('#activity','',url=>url.includes('2024-02-29')?
        [{type:'할 일',title:'정리하기',url:'/todo?task=8'}]:
        {start:'2024-01-01',activeDays:1,total:1,streak:{current:0,longest:1},
            days:[{date:'2024-02-29',count:1,tasks:1}]});
    await settle();
    const filter=page.root.all().find(n=>n['aria-label']==='활동 종류');
    filter.value='tasks';
    await filter.onchange();
    const cell=page.root.all().find(n=>n.title?.startsWith('2024-02-29'));
    cell.dispatchEvent(new Event('click'));
    await settle();
    assert.deepEqual(page.requests,['/api/studio/activity','/api/studio/activity?type=tasks',
        '/api/studio/activity/2024-02-29?type=tasks']);
    assert.ok(page.body.all().some(n=>n.href==='/todo?task=8'&&n.textContent==='정리하기'));
});

test('archived projects are hidden from active projects and can be opened from the archive',async()=>{
    const page=workspace('#projects','',()=>[{id:1,title:'준비'}, {id:2,title:'지난 모임',archived:true}]);
    await settle();
    assert.ok(page.root.all().some(n=>n.href==='#projects/1'));
    assert.doesNotMatch(page.root.textContent,/지난 모임/);
    await page.root.all().find(n=>n.textContent==='보관한 프로젝트').onclick({preventDefault(){}});
    assert.ok(page.root.all().some(n=>n.href==='#projects/2'));
    assert.ok(!page.root.all().some(n=>n.href==='#projects/1'));
    assert.deepEqual(page.requests,['/api/studio/projects']);
});

test('the block menu keeps selected lines and assigns each task its own due date',async()=>{
    const page=workspace('#projects','',()=>[]);
    await settle();
    const input=new Element('textarea');
    input.value='머리\n하나\n둘\n끝';
    input.selectionStart=input.value.indexOf('하나');
    input.selectionEnd=input.value.indexOf('\n끝');
    const click=(root,label)=>root.all().find(n=>n.tag==='button'&&n.textContent===label).onclick({preventDefault(){}});
    await click(page.blocks.tools(input,'memo'),'＋ 블록');
    await click(page.body.children.at(-1),'할 일');
    assert.equal(input.value,'머리\n- [ ] 하나 @+0\n- [ ] 둘 @+0\n끝');
});

test('closing a project memo waits for a successful draft and keeps the editor open on failure',async()=>{
    const drafts=[];
    const page=workspace('#projects/5','',(url,options)=>{
        if(url==='/api/studio/token')return {token:'draft'};
        if(url==='/api/studio/projects/5/drafts'){
            drafts.push(JSON.parse(options.body));
            if(drafts.length===1)throw Error('offline');
            return {};
        }
        return {id:5,title:'모임',room:'room',body:'공동 메모',revision:4,people:[],cards:[],links:[]};
    });
    await settle();
    page.setConfirm(()=>true);
    const click=(root,label)=>root.all().find(n=>n.tag==='button'&&n.textContent===label).onclick({preventDefault(){}});
    await click(page.root,'메모 수정');
    const editor=page.body.children.at(-1);
    const input=editor.all().find(n=>n.tag==='textarea');
    input.value='놓치면 안 되는 초안';
    input.dispatchEvent(new Event('input'));
    await click(editor,'닫기');
    await settle();
    assert.equal(editor.open,true);
    assert.match(editor.textContent,/임시저장에 실패/);
    assert.equal(input.value,'놓치면 안 되는 초안');
    await click(editor,'닫기');
    await settle();
    assert.equal(editor.open,false);
    assert.equal(drafts[0].body,input.value);
    assert.equal(drafts[0].revision,4);
    assert.deepEqual(drafts[0],drafts[1]);
});

test('a concurrent project edit keeps my private draft and merges onto the latest revision only after review',async()=>{
    const notes=[],drafts=[];
    const page=workspace('#projects/5','',(url,options)=>{
        if(url==='/api/studio/token')return {token:'draft'};
        if(url.endsWith('/drafts')){
            drafts.push(JSON.parse(options.body));
            return {};
        }
        if(options.method==='PUT'){
            notes.push(JSON.parse(options.body));
            if(notes.length===1)return Response.json({message:'conflict'},{status:409});
            return {};
        }
        return {id:5,title:notes.length?'바뀐 이름':'모임',room:'room',body:notes.length?'다른 사람의 변경':'공동 메모',
            revision:notes.length?5:4,people:[],cards:[],links:[]};
    });
    await settle();
    const find=(root,label)=>root.all().find(n=>n.tag==='button'&&n.textContent===label);
    const click=(root,label)=>find(root,label).onclick({preventDefault(){}});
    await click(page.root,'메모 수정');
    const editor=page.body.children.at(-1);
    const input=editor.all().find(n=>n.tag==='textarea');
    input.value='내가 추가한 줄';
    input.dispatchEvent(new Event('input'));
    await click(editor,'저장');
    assert.equal(editor.open,true);
    assert.match(editor.textContent,/다른 사람의 변경/);
    assert.equal(find(editor,'저장').hidden,true);
    assert.equal(input.value,'내가 추가한 줄');
    assert.equal(drafts.length,1);
    assert.equal(drafts[0].key,notes[0].draftKey);
    assert.equal(drafts[0].revision,4);
    assert.equal(drafts[0].body,input.value);
    await click(editor,'최신 내용과 합치기');
    assert.equal(input.value,'다른 사람의 변경\n\n내가 추가한 줄');
    assert.equal(find(editor,'저장').hidden,false);
    await click(editor,'저장');
    assert.equal(editor.open,false);
    assert.equal(notes.length,2);
    assert.deepEqual(notes[1],{title:'바뀐 이름',body:input.value,revision:5,draftKey:drafts[0].key});
});

test('project checklist changes only the clicked line and sends the item revision',async()=>{
    const changes=[];
    const card={id:5,taskId:8,editable:true,body:'계획',state:'OPEN',itemRevision:3,
        description:'- [ ] 하나\n```\n- [ ] 코드\n```\n- [ ] 하나'};
    const page=workspace('#projects/3','',(url,options)=>{
        if(url==='/api/studio/token')return {token:'csrf'};
        if(url.endsWith('/cards/5/description')){
            changes.push(JSON.parse(options.body));
            return {};
        }
        return {id:3,title:'모임',body:'',cards:[card],links:[],people:[]};
    });
    await settle();
    const checks=page.root.all().filter(n=>n.tag==='input'&&n.type==='checkbox');
    const last=checks.at(-1);
    last.checked=true;
    last.dispatchEvent(new Event('change'));
    await settle();
    assert.deepEqual(changes,[{description:'- [ ] 하나\n```\n- [ ] 코드\n```\n- [x] 하나',itemRevision:3}]);
});

test('refund notifications open the right order list and history after completion',async()=>{
    const page=workspace('#store','?orders=purchases',url=>{
        if(url.endsWith('/orders/12/refund'))return [{action:'DECLINE',reason:'추가 확인 필요',happenedAt:'2026-12-24T13:30:00'}];
        assert.equal(url,'/api/studio/templates/orders?page=0&sales=false');
        return [{transactionId:12,refundId:13,title:'템플릿',boughtAt:'2026-12-24T09:00:00',price:500}];
    });
    await settle();
    await page.root.all().find(n=>n.textContent==='환불 처리 이력').onclick({preventDefault(){}});
    assert.match(page.body.textContent,/거절.*추가 확인 필요/);
});

test('profile visitor preview posts unsaved changes without saving',async()=>{
    const sent=[];
    const page=workspace('#profile','',(url,options)=>{
        if(url.endsWith('/token'))return {token:'csrf'};
        if(url.endsWith('/options'))return {boards:[],projects:[],templates:[],challenges:[]};
        if(url.includes('/preview?')){
            sent.push([url,options.method,JSON.parse(options.body).intro]);
            return {own:false,intro:'저장 전',extras:[]};
        }
        return {own:true,intro:'원본',revision:1};
    });
    await settle();
    page.root.all().find(n=>n.tag==='textarea').value='저장 전';
    await page.root.all().find(n=>n.textContent==='팔로워 미리보기').onclick({preventDefault(){}});
    await new Promise(resolve=>setTimeout(resolve,5));
    assert.deepEqual(sent,[['/api/studio/profile/preview?follower=true','POST','저장 전']]);
    assert.match(page.root.textContent,/팔로워 · 비구매자 기준.*저장 전/);
});
