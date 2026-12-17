(() => {
    const {api,el,row,panel,button,caption,field,select,dialog,notify,clock} = Study;
    const root = document.querySelector('#workspace');
    const title = value => el('h2',{},value);
    const label = value => el('span',{class:'studio-grow'},value);
    const link = (text,href) => el('a',{href,class:'studio-btn'},text);
    const item = (...nodes) => el('div',{class:'studio-item'},row(...nodes));
    const empty = text => panel(caption(text));
    const current = new Date(Date.now()+9*3600000).toISOString().slice(0,10);
    let selectedMonth = current.slice(0,7);
    let folder = '';
    let room = new URLSearchParams(location.search).get('room');
    let timer;
    let generation = 0;

    async function month() {
        const pick = field('조회 월',{type:'month',value:selectedMonth});
        pick.onchange = () => { if (pick.value) { selectedMonth=pick.value; render(); } };
        const m = await api('/month/'+selectedMonth);
        const grid = el('div',{class:'month-grid'},[...'일월화수목금토'].map(day=>caption(day)));
        const agenda = panel();
        const data = Object.groupBy ? Object.groupBy(m.entries,e=>e.day) : m.entries.reduce((all,e)=>{
            (all[e.day]??=[]).push(e); return all;
        },{});
        const [year,number] = selectedMonth.split('-').map(Number);
        const count = new Date(year,number,0).getDate();
        for (let i=0;i<new Date(year,number-1,1).getDay();i++) grid.append(el('span'));
        function show(date) {
            grid.querySelectorAll('button').forEach(b=>b.classList.toggle('primary',b.dataset.date===date));
            const entries = date ? data[date] || [] : m.entries;
            agenda.replaceChildren(title(date || '한 달 전체'),...entries.map(e=>item(caption(e.day.slice(5)+' · '+e.kind),
                e.link ? el('a',{href:e.link},e.title) : label(e.title))),...(entries.length?[]:[caption('이 날의 기록이 없어요.')]));
        }
        for (let n=1;n<=count;n++) {
            const date=selectedMonth+'-'+String(n).padStart(2,'0');
            const b=button(n,()=>show(date));
            b.dataset.date=date;
            b.append(el('small',{},data[date]?.length ? data[date].length+'건' : date===current?'오늘':''));
            grid.append(b);
        }
        show();
        return [panel(row(title('한 달의 기록'),pick,button('전체',()=>show())),
            el('p',{},'할 일 완료 '+m.completed+'건 · 글 '+m.posts+'개 · 일기 '+m.diaries+'편 · 집중 '+m.minutes+'분'),grid),agenda];
    }

    async function focus(revision) {
        const f=await api('/focus');
        const duration=field('집중 시간(분)',{type:'number',min:5,max:90,value:f.minutes||25});
        const remaining=el('div',{class:'focus-display'});
        const end=Date.now()+f.remaining;
        function tick() {
            const seconds=Math.ceil((end-Date.now())/1000);
            if (seconds<=0) {
                clearInterval(timer);
                notify('집중을 마쳤어요. 잠시 쉬어 가세요.');
                render();
            }
            remaining.textContent=clock(seconds);
        }
        if(f.remaining && generation===revision) {
            timer=setInterval(tick,500);
            tick();
        } else {
            duration.oninput=()=>remaining.textContent=clock(duration.value*60);
            duration.oninput();
        }
        return [panel(title('집중 타이머'),remaining,f.remaining ?
            button('중단하기',async()=>{await api('/focus','DELETE');render();},'danger') :
            row(duration,'분',button('시작',async()=>{await api('/focus?minutes='+Number(duration.value),'POST');render();},'primary')),
            caption('시간을 채우면 자동으로 기록돼요. 중단한 시간은 제외해요.')),
            panel(title('집중 기록'),row('오늘 '+f.today+'분','최근 7일 '+f.week+'분'))];
    }

    async function posts() {
        const list=await api('/posts');
        const states={DRAFT:'임시저장',SCHEDULED:'예약',TRASH:'휴지통'};
        function card(p) {
            const path='/posts/'+p.id;
            const trash=p.status==='TRASH';
            const time=field('예약 시각 (한국 시간)',{type:'datetime-local',value:p.at?.slice(0,16)});
            const content=el('textarea',{class:'note-body',maxlength:255,'aria-label':'본문'},p.content);
            const visibility=select('공개 범위',[['PUBLIC','공개'],['PRIVATE','비공개']],p.visibility);
            async function save(publish,at) {
                if(at==='') throw Error('예약 시각을 선택해 주세요.');
                await api(path,'PUT',{content:content.value,visibility:visibility.value,publish,at});
                render();
            }
            return panel(row(title(states[p.status]),p.at && caption((trash?'자동 삭제 ':'발행 ')+p.at.slice(0,16).replace('T',' '))),
                row(p.photos.map(src=>el('img',{src,loading:'lazy',class:'post-thumb',alt:'첨부 사진'}))),
                trash?label(p.content):content,trash ? button('원본 복구',async()=>{await api(path+'/restore','POST'); render();}) :
                    row(visibility,time,button('예약',()=>save(false,time.value)),button('임시저장',()=>save(false,null)),
                        button('지금 발행',()=>save(true,null),'primary')),
                button('영구 삭제',async()=>{
                    if(confirm('사진과 글을 영구 삭제할까요?')) {await api(path,'DELETE');render();}
                },'danger'));
        }
        return [row(title('게시글 보관함'),link('새 글','/board/write')),caption('삭제한 글은 30일 동안 복구할 수 있어요.'),
            ...(list.length?list.map(card):[empty('보관된 글이 없어요.')])];
    }

    async function openNote(n) {
        const path='/notes/'+n.id;
        const note=await api(path);
        const readonly=n.role==='READ';
        const name=field('제목',{value:note.title,readonly,maxlength:120});
        const body=el('textarea',{class:'note-body',readonly,'aria-label':'메모 본문'},note.content);
        const dir=field('폴더 이름',{value:n.folder||'',maxlength:50});
        const d=dialog('메모',name,body,!readonly&&button('변경사항 저장',async()=>{
            await api(path,'PUT',{title:name.value,content:body.value,version:note.version,operationKey:crypto.randomUUID()});
            d.close();notify('저장했어요.');render();
        },'primary'),row(dir,button('폴더 이동',async()=>{
            await api(path+'/folder','PUT',{name:dir.value});folder=dir.value.trim();render();notify('폴더를 변경했어요.');
        })));
        if(n.role!=='OWNER') return;
        const email=field('회원 이메일',{type:'email'});
        const role=select('권한',[['READ','읽기'],['EDIT','편집']]);
        const share=async(email,role)=>{
            await api(path+'/share','POST',{email,role});
            d.close();render();notify('공유 설정을 변경했어요.');
        };
        d.append(title('회원과 공유'),caption('같은 이메일을 입력하면 권한을 변경할 수 있어요.'),
            row(email,role,button('적용',()=>share(email.value,role.value))),
            ...n.grants.map(g=>row(label(g.email),g.role==='EDIT'?'편집':'읽기',button('해제',()=>share(g.email,'REMOVE')))));
    }

    async function notes() {
        const list=await api('/notes');
        const dirs=[...new Set(list.map(n=>n.folder).filter(Boolean))];
        if(folder && !dirs.includes(folder)) folder='';
        const picker=select('폴더',[['','전체'],...dirs.map(v=>[v,v])],folder);
        picker.onchange=()=>{folder=picker.value;render();};
        return [panel(row(title('내 메모와 공유받은 메모'),picker),caption('메모를 열어 폴더 이름을 입력하면 새 폴더로 이동해요.'),
            ...list.filter(n=>!folder||n.folder===folder).map(n=>item(label(n.title),caption(n.folder||'미분류'),
                caption(n.role==='OWNER'?'내 메모':n.owner+(n.role==='EDIT'?' · 편집':' · 읽기')),button('열기',()=>openNote(n)))),
            !list.length&&caption('메모가 없어요.'))];
    }

    function meetingPanel(path, code) {
        const rows = el('div');
        const names = {YES:'참석', NO:'불참', MAYBE:'미정'};
        let page = 0;
        function meeting(m) {
            const url = path + '/meetings/' + m.id;
            const responses = m.replies.map(r => r.name + ' · ' + names[r.answer]).join(' / ');
            const my = m.replies.find(r => r.mine)?.answer;
            const edit = () => {
                const notes = el('textarea', {class:'note-body', maxlength:8000, 'aria-label':'공동 회의록'}, m.notes || '');
                const at = field('약속 시각 · 한국 시간', {type:'datetime-local', value:m.at.slice(0,16)});
                const d = dialog('공동 회의록', caption(m.title), m.manager && row('약속 시각 (한국)',at), notes,
                    button('저장',async()=>{
                        if (m.manager && !at.value) throw Error('약속 시각을 확인해 주세요.');
                        await api(url,'PUT',{revision:m.revision, notes:notes.value, at:m.manager ? at.value : null});
                        d.close();
                        render();
                    },'primary'));
            };
            return el('article',{class:'studio-item'},el('strong',{},m.title),
                caption(m.at.replace('T',' ')+' · 한국 시간'), row(...Object.entries(names).map(([value,name]) =>
                    button(name,async()=>{await api(url+'/attendance?answer='+value,'PUT'); render();}, my===value?'primary':''))),
                caption(responses || '아직 응답이 없어요.'),
                row(button(m.manager?'회의록 · 일정 변경':'공동 회의록',edit),
                    link('통화하러 가기','/chat/chatRoom?roomId='+encodeURIComponent(code))));
        }
        const more = button('더 보기', load);
        async function load() {
            const data = await api(path+'/meetings?page='+page);
            if (!page && !data.length) rows.append(caption('채팅 투표를 약속으로 확정하면 여기에 표시됩니다.'));
            rows.append(...data.map(meeting));
            more.hidden = data.length < 10;
            page++;
        }
        more.hidden = true;
        load().catch(error => {rows.append(caption(error.message)); more.hidden = false;});
        return panel(title('모임 · 회의록'), rows, more, link('투표에서 약속 확정','/organizer?tab=rooms&room='+encodeURIComponent(code)));
    }

    async function rooms() {
        const list=await api('/rooms');
        if(!list.length) return [empty('참여 중인 채팅방이 없어요.')];
        if(!list.some(r=>r.id===room)) room=list[0].id;
        const pick=select('채팅방',list.map(r=>[r.id,r.name]),room);
        pick.onchange=()=>{room=pick.value;render();};
        const path='/rooms/'+encodeURIComponent(room);
        const data=await api(path);
        const notice=field('공지 입력 · 비우면 해제',{value:data.announcement||'',maxlength:500,class:'studio-grow'});
        const body=field('그룹 할 일',{maxlength:255,class:'studio-grow'});
        const due=field('마감일',{type:'date'});
        const person=select('담당자',data.members.map(m=>[m.id,m.name]));
        const change=async(...args)=>{await api(...args);render();};
        return [row(title('채팅방 관리'),pick), meetingPanel(path,room),
            panel(title('방장 공지'),data.host ? row(notice,button('저장',()=>change(path+'/notice','PUT',{body:notice.value}))) :
                el('p',{},data.announcement||'등록된 공지가 없어요.')),
            panel(title('고정한 메시지'),...data.pins.map(p=>item(label(p.text),
                button('해제',()=>change('/pins/'+p.id+'?pinned=false','PUT')))),
                !data.pins.length&&caption('메시지 메뉴에서 고정할 수 있어요.')),
            panel(title('그룹 할 일'),row(body,person,due,button('배정',()=>change(path+'/tasks','POST',
                {body:body.value,assignee:Number(person.value),due:due.value||null}),'primary')),
                ...data.tasks.map(t=>item(label((t.done?'✓ ':'')+t.body),caption(t.assignee+' · '+(t.due||'기한 없음')),
                    t.editable&&button(t.done?'다시 열기':'완료',()=>change('/tasks/'+t.id+'?done='+!t.done,'PUT')),
                    t.removable&&button('삭제',()=>change('/tasks/'+t.id,'DELETE'),'danger'))))];
    }

    async function muted() {
        const list=await api('/muted');
        return [panel(title('피드에서 숨긴 작성자'),caption('팔로우 상태는 그대로 유지해요.'),
            ...list.map(u=>item(label(u.name),button('다시 보기',async()=>{await api('/mute/'+u.id+'?mute=false','PUT');render();}))))];
    }

    async function render() {
        const revision=++generation;
        clearInterval(timer);
        const pages={month,focus,posts,notes,rooms,muted,ops:window.studyOps};
        const key=location.hash.slice(1);
        const tab=Object.hasOwn(pages,key)&&pages[key]?key:'month';
        document.querySelectorAll('#studio-nav a').forEach(a=>a.toggleAttribute('aria-current',a.hash==='#'+tab));
        root.replaceChildren(caption('불러오는 중…'));
        try {
            const nodes=await pages[tab](revision);
            if (generation===revision) root.replaceChildren(...nodes);
        } catch(e) {
            if(generation===revision) root.replaceChildren(panel(e.message,button('다시 시도',render)));
        }
    }
    window.addEventListener('hashchange',render);
    render();
})();
