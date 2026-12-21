(() => {
    const {api,el,row,panel,button,caption,field,select,dialog,notify,clock} = Study;
    const root = document.querySelector('#workspace');
    const title = value => el('h2',{},value);
    const label = value => el('span',{class:'studio-grow'},value);
    const link = (text,href) => el('a',{href,class:'studio-btn'},text);
    const item = (...nodes) => el('div',{class:'studio-item'},row(...nodes));
    const empty = text => panel(caption(text));
    const current = new Date(Date.now()+9*3600000).toISOString().slice(0,10);
    const params=new URLSearchParams(location.search);
    const {agenda, addTask, monthView, dayLabel, monday, shift} = StudyCalendar;
    const requestedDay = params.get('date');
    let selectedDay = /^\d{4}-\d{2}-\d{2}$/.test(requestedDay) && !Number.isNaN(Date.parse(requestedDay)) &&
        new Date(requestedDay).toISOString().slice(0,10) === requestedDay ? requestedDay : current;
    let selectedMonth = selectedDay.slice(0,7);
    let openReview = params.get('review') === '1';
    function workspaceLink(tab, code, extra = {}) {
        const query = new URLSearchParams();
        if (code) query.set('room', code);
        if (params.has('embedded')) query.set('embedded', '1');
        for (const [name, value] of Object.entries(extra)) query.set(name, value);
        return '/studio' + (query.size ? '?' + query : '') + '#' + tab;
    }
    const roomLink = (code, type, id) => workspaceLink('rooms', code, {[type]:id});
    const chatLink = code => workspaceLink('chat', code);
    const {organizer, folders, trash, chat, quiet, reports} = createStudioOrganizer({render, roomTabs, chatLink});

    async function today() {
        const [m,f]=await Promise.all([api('/month/'+current.slice(0,7)),api('/focus')]);
        const plans = m.entries.filter(e => e.day === current);
        return [panel(el('div',{class:'cal-heading'},title('오늘 · ' + dayLabel(current)),addTask(current)),
            agenda(plans)),row(link('메모 쓰기','/memos'),link('모임 열기','#rooms'),
            link(f.remaining?'타이머 보기':'집중 시작','#focus'),caption('오늘 집중 '+f.today+'분'))];
    }

    async function tasks() {
        const list=await api('/focus/targets');
        const section=(kind,heading,href)=>panel(row(title(heading),link('관리',href)),
            ...list.filter(t=>t.kind===kind).map(t=>item(el('a',{class:'studio-grow',href:t.room?
                roomLink(t.room,'task',t.id):'/todo?task='+t.id},t.title),caption('이번 주 '+t.minutes+'분'),
                button('25분 집중',async()=>{
                    await api('/focus/target?minutes=25&kind='+t.kind+'&id='+t.id,'POST');
                    location.hash='focus';
                }))));
        return [caption('진행할 일과 이번 주에 기록한 집중 시간을 함께 표시합니다.'),
            section('TODO','개인 할 일','/todo'),section('TASK','담당 그룹 할 일',roomLink(room,'section','tasks'))];
    }
    async function saved() {
        const query=field('폴더 또는 메시지 검색',{type:'search',maxlength:120});
        const result=el('div');
        let page=0;
        async function load() {
            const list=await api('/saved?'+new URLSearchParams({query:query.value,page}));
            result.replaceChildren(...list.map(m=>{
                const path='/saved/'+encodeURIComponent(m.id);
                const name=field('폴더',{value:m.folder,maxlength:40});
                return panel(el('a',{href:'/chat/chatRoom?roomId='+encodeURIComponent(m.room)+'&messageId='+encodeURIComponent(m.id)},m.text),
                    row(name,button('이동',async()=>{await api(path,'PUT',{body:name.value});await load();}),
                        button('저장 해제',async()=>{await api(path,'DELETE');await load();})));
            }),row(page>0&&button('이전',()=>{page--;return load();}),list.length===30&&button('다음',()=>{page++;return load();})));
            if(!list.length) result.append(caption('표시할 저장 메시지가 없어요.'));
        }
        const search=button('검색',()=>{page=0;return load();});
        query.onkeydown=e=>{if(e.key==='Enter'&&!e.isComposing)search.click();};
        await load();
        return [row(title('내 저장 메시지'),query,search),result];
    }
    let folder = '';
    let room = params.get('room');
    let timer;
    let generation = 0;

    function tabs(name, active, links, href = key => '#' + key) {
        return el('nav', {class:'cal-tabs','aria-label':name},
            Object.entries(links).map(([key,text]) =>
                el('a', {href:href(key), 'aria-current':active === key && 'page'}, text)));
    }
    function roomTabs(code, active) {
        return tabs('채팅방 메뉴', active, {meetings:'약속', tasks:'그룹 할 일', manage:'권한·공지', chat:'설정·예약'},
            key => key === 'chat' ? chatLink(code) : roomLink(code, 'section', key));
    }

    async function week() {
        const start = monday(selectedDay);
        const end = shift(start,6);
        const months = [...new Set([start.slice(0,7),end.slice(0,7)])];
        const list = (await Promise.all(months.map(m=>api('/month/'+m)))).flatMap(m=>m.entries);
        const weeksAgo = (Date.parse(monday(current))-Date.parse(start))/604800000;
        function move(date) {
            selectedDay = date;
            selectedMonth = date.slice(0,7);
            render();
        }
        const controls = el('div',{class:'cal-heading'}, title(start.slice(0,4)+'년 '+dayLabel(start)+' – '+dayLabel(end)),
            el('button',{type:'button',class:'cal-step','aria-label':'지난주',onclick:()=>move(shift(selectedDay,-7))},'‹'),
            el('button',{type:'button',class:'cal-step','aria-label':'다음 주',onclick:()=>move(shift(selectedDay,7))},'›'),
            button('이번 주',()=>move(current)));
        const days = Array.from({length:7},(_,i)=>{
            const date = shift(start,i);
            const entries = list.filter(e=>e.day===date);
            const heading = el('h3',{},el('time',{datetime:date,'aria-current':date===current && 'date'},dayLabel(date)));
            const body = entries.length ? agenda(entries) : null;
            return el('section',{class:'cal-day'},heading,body,addTask(date,true));
        });
        return [el('div',{class:'cal-week'},controls,...days),
            weeksAgo>=0 && weeksAgo<=52 && link('주간 회고','/todo/week?weeksAgo='+weeksAgo)].filter(Boolean);
    }

    async function month() {
        const m = await api('/month/'+selectedMonth);
        const view = monthView({
            month:m.month, today:current, entries:m.entries, selected:selectedDay,
            onSelect(date) { selectedDay = date; },
            onMonth(value, date) { selectedMonth = value; selectedDay = date || current; render(); }
        });
        const review = el('details',{class:'cal-review'},el('summary',{},Number(m.month.slice(5))+'월 회고'),
            row('할 일 완료 '+m.completed+'건', '글 '+m.posts+'개', '일기 '+m.diaries+'편', '집중 '+m.minutes+'분'));
        if (openReview) {
            openReview = false;
            review.open = true;
            target(review,true);
        }
        return [view,review];
    }

    async function focus(revision) {
        const f=await api('/focus');
        const tasks=await api('/focus/targets');
        const choices=select('집중할 할 일',[['','자유 집중'],...tasks.map(t=>[t.kind+'-'+t.id,(t.room?'그룹 · ':'개인 · ')+t.title])]);
        async function start() {
            const [kind,id]=choices.value.split('-');
            const url=kind?'/focus/target?kind='+kind+'&id='+id+'&':'/focus?';
            await api(url+'minutes='+Number(duration.value),'POST');
            render();
        }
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
            row(choices,duration,'분',button('시작',start,'primary')),
            caption('시간을 채우면 자동으로 기록돼요. 중단한 시간은 제외해요.')),
            panel(title('집중 기록'),row('오늘 '+f.today+'분','최근 7일 '+f.week+'분',link('할 일별 집중 시간','#tasks'),link('주간 회고','/todo/week')))];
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
                p.price > 0 && caption('유료 · '+p.price.toLocaleString('ko-KR')+'원 · '+p.preview),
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

    function protect(d,dirty) {
        const leave = e => { if (dirty()) { e.preventDefault(); e.returnValue=''; } };
        window.addEventListener('beforeunload',leave);
        d.guard=()=>!dirty() || confirm('저장하지 않은 변경을 버리고 닫을까요?');
        d.addEventListener('close',()=>window.removeEventListener('beforeunload',leave),{once:true});
    }

    async function openNote(n) {
        const path='/notes/'+n.id;
        let original=await api(path);
        const readonly=n.role==='READ';
        const name=field('제목',{value:original.title,readonly,maxlength:120});
        const body=el('textarea',{class:'note-body',readonly,'aria-label':'메모 본문'},original.content);
        const dir=field('폴더 이름',{value:n.folder||'',maxlength:50});
        const changes=el('div');
        const dirty=()=>!readonly && (body.value!==original.content || name.value!==original.title);
        const preview=(text,value)=>panel(title(text),el('strong',{},value.title),el('pre',{},value.content));
        function replace(value) {
            if(dirty() && !confirm('작성 중인 내용을 선택한 버전으로 바꿀까요?')) return;
            name.value=value.title; body.value=value.content;
            body.focus();
        }
        let pending, copy;
        async function saveCopy() {
            if (!copy || copy.title!==name.value || copy.content!==body.value)
                copy={title:name.value, content:body.value, color:'MINT', pinned:false, creationKey:crypto.randomUUID()};
            const token=await fetch('/api/memos/csrf',{cache:'no-store'});
            if(!token.ok) throw Error('개인 메모를 열 수 없어요. 로그인 상태를 확인해 주세요.');
            const csrf=await token.json();
            const saved=await fetch('/api/memos',{method:'POST',headers:{
                'Content-Type':'application/json',[csrf.headerName]:csrf.token
            },body:JSON.stringify(copy)});
            if(!saved.ok) throw Error('새 메모로 보관하지 못했어요. 잠시 후 다시 시도해 주세요.');
            notify('내 메모에 사본을 저장했어요. 공유된 원본은 그대로예요.');
            render();
        }
        async function save() {
            if (!pending || pending.title!==name.value || pending.content!==body.value || pending.version!==original.version)
                pending={title:name.value,content:body.value,version:original.version,operationKey:crypto.randomUUID()};
            const draft=pending;
            try {
                const saved=await api(path,'PUT',draft);
                original={...draft,version:saved.version};
                pending=null;
                changes.replaceChildren();
                if(!dirty()) d.close();
                notify('저장했어요.');render();
            } catch(error) {
                if(error.status!==409) throw error;
                const latest=await api(path);
                changes.replaceChildren(title('다른 편집 내용이 있어요. 두 버전을 확인해 주세요.'),
                    row(preview('내 입력',draft),preview('최신 저장본',latest)),
                    row(button('내 입력 복사',async()=>{await navigator.clipboard.writeText(name.value+'\n'+body.value);notify('복사했어요.');}),
                        button('새 메모로 보관',saveCopy),
                        button('최신본에서 다시 편집',()=>{
                            replace(latest);
                            if(body.value===latest.content && name.value===latest.title) {original=latest;changes.replaceChildren();}
                        }),button('내 입력을 유지하고 병합',()=>{original=latest;notify('최신본을 참고해 편집한 다음 저장해 주세요.');})));
            }
        }
        const d=dialog('메모',name,body,!readonly&&button('변경사항 저장',save,'primary'),changes,
            row(dir,button('폴더 이동',async()=>{
                await api(path+'/folder','PUT',{name:dir.value});folder=dir.value.trim();render();notify('폴더를 변경했어요.');
            })));
        protect(d,dirty);
        if(n.role!=='OWNER') return;
        const email=field('회원 이메일',{type:'email'});
        const role=select('권한',[['READ','읽기'],['EDIT','편집']]);
        const list=el('div'), history=el('div');
        const grants=rows=>list.replaceChildren(...rows.map(g=>row(label(g.email),g.role==='EDIT'?'편집':'읽기',
            button('해제',()=>share(g.email,'REMOVE')))));
        const share=async(email,role)=>{
            await api(path+'/share','POST',{email,role});
            const updated=(await api('/notes')).find(x=>x.id===n.id);
            if(updated) grants(updated.grants);
            notify('공유 설정을 변경했어요. 작성 중인 내용은 저장할 때 반영돼요.');
        };
        grants(n.grants);
        d.append(title('회원과 공유'),caption('같은 이메일을 입력하면 권한을 변경할 수 있어요.'),
            row(email,role,button('적용',()=>share(email.value,role.value))),list,
            button('작업실 변경 이력',async()=>{
                const edits=await api(path+'/edits');
                history.replaceChildren(caption('최근 '+edits.length+'개 · 이전 버전을 불러온 후 저장하면 복원돼요.'),
                    ...edits.map(h=>el('details',{},el('summary',{},h.editor+' · '+h.savedAt.slice(0,16).replace('T',' ')),
                        preview('수정 전',h),preview('수정 후',{title:h.afterTitle,content:h.afterContent}),
                        button('이전 버전 불러오기',()=>replace(h)))));
            }),history);
    }

    async function notes() {
        const [list,clips]=await Promise.all([api('/notes'),api('/video-notes').catch(()=>[])]);
        const marks=new Map(clips.map(v=>[v.memo,v]));
        const video=id=>{
            const clip=marks.get(id);
            if(!clip) return null;
            return clip.available ? link(clock(clip.at)+'부터 보기','/recommendation?id='+clip.video+'&t='+clip.at) :
                caption('추천에서 내려간 영상입니다.');
        };
        const dirs=[...new Set(list.map(n=>n.folder).filter(Boolean))];
        if(folder && !dirs.includes(folder)) folder='';
        const picker=select('폴더',[['','전체'],...dirs.map(v=>[v,v])],folder);
        picker.onchange=()=>{folder=picker.value;render();};
        return [panel(row(title('내 메모와 공유받은 메모'),picker,link('메모 작성 · 관리','/memos'),link('휴지통','#trash')),caption('메모를 열어 폴더 이름을 입력하면 새 폴더로 이동해요.'),
            ...list.filter(n=>!folder||n.folder===folder).map(n=>item(label(n.title),video(n.id),caption(n.folder||'미분류'),
                caption(n.role==='OWNER'?(n.grants?.length?'공유 중':'내 메모'):n.owner+(n.role==='EDIT'?' · 편집':' · 읽기')),button('열기',()=>openNote(n)))),
            !list.length&&caption('메모가 없어요.'))];
    }

    async function confirmPolls(path) {
        const detail=await organizer(path);
        const list=[];
        for(const p of detail.polls.filter(p=>p.closed && detail.canConfirm.includes(p.id))) {
            const max=Math.max(...p.counts);
            if(!max) continue;
            const date=field('약속 시각 · 한국 시간',{type:'datetime-local'});
            list.push(item(label(p.title),date,...p.options.map((name,index)=>p.counts[index]===max &&
                button(name+' · '+max+'표 확정',async()=>{
                    if(!date.value) throw Error('약속 시각을 선택해 주세요.');
                    if(confirm(name+' · '+date.value.replace('T',' ')+'에 확정할까요?')) {
                        await organizer(path+'/meeting',{pollId:p.id,option:index,at:date.value});
                        await render();
                    }
                }))));
        }
        return list.length ? el('details',{class:'studio-panel'},el('summary',{},'약속을 확정할 투표 '+list.length+'건'),...list) : null;
    }

    const states={OPEN:'대기',DOING:'진행 중',DONE:'완료'};
    function taskEditor(path,data,task,meetingId,selection='',onSaved) {
        const key=crypto.randomUUID();
        const body=field('그룹 할 일',{value:task?.body||selection,maxlength:255,class:'studio-grow'});
        const due=field('마감일',{type:'date',value:task?.due});
        const person=select('담당자',data.members.map(m=>[m.id,m.name]),task?.assigneeId);
        if(task && !task.removable) person.disabled=true;
        const state=select('진행 상태',Object.entries(states),task?.state);
        const d=dialog(task?'할 일 편집':meetingId?'회의록에서 배정':'새 그룹 할 일',body,row(person,due,task&&state),
            button(task?'저장':'배정',async()=>{
                const values={body:body.value,due:due.value||null,assignee:Number(person.value)};
                if(task) await api('/tasks/'+task.id,'PATCH',{...values,state:state.value,revision:task.revision});
                else await api(path+'/tasks','POST',{...values,key,meetingId});
                d.close();onSaved?.();render();
            },'primary'));
    }

    function target(node,match) {
        if(match) {node.classList.add('studio-target');node.tabIndex=-1;}
        return node;
    }

    let activeMeeting = params.get('meeting');
    async function meetingPanel(path, code, data) {
        const rows = el('div');
        const names = {YES:'참석', NO:'불참', MAYBE:'미정'};
        const selected=activeMeeting;
        let page = 0;
        const seen=new Set();
        function meeting(m) {
            seen.add(m.id);
            const url = path + '/meetings/' + m.id;
            const responses = m.replies.map(r => r.name + ' · ' + names[r.answer]).join(' / ');
            const my = m.replies.find(r => r.mine)?.answer;
            const related=data.tasks.filter(t=>t.meetingId===m.id);
            const edit = () => {
                const notes = el('textarea', {class:'note-body', maxlength:8000, 'aria-label':'공동 회의록'}, m.notes || '');
                const at = field('약속 시각 · 한국 시간', {type:'datetime-local', value:m.at.slice(0,16)});
                const dirty=()=>notes.value!==(m.notes||'') || (m.manager && at.value!==m.at.slice(0,16));
                const linked=el('div');
                const draw=()=>linked.replaceChildren(...related.map(t=>item(label(t.body),caption(t.assignee+' · '+states[t.state]),
                    t.editable && button('수정',()=>taskEditor(path,data,t,null,'',refresh)))));
                async function refresh() {
                    const updated=await api(path);
                    related.splice(0,related.length,...updated.tasks.filter(t=>t.meetingId===m.id));draw();
                }
                const d = dialog('공동 회의록', caption(m.title), m.manager && row('약속 시각 (한국)',at), notes,
                    row(button('저장',async()=>{
                        if (m.manager && !at.value) throw Error('약속 시각을 확인해 주세요.');
                        await api(url,'PUT',{revision:m.revision, notes:notes.value, at:m.manager ? at.value : null});
                        d.close();render();
                    },'primary'),button('선택한 문장 배정',()=>{
                        const value=notes.value.slice(notes.selectionStart,notes.selectionEnd).trim();
                        if(!value || value.length>255) throw Error('회의록에서 255자 이내로 문장을 선택해 주세요.');
                        taskEditor(path,data,null,m.id,value,()=>refresh().catch(notify));
                    })),caption('배정은 즉시 반영돼요. 수정한 회의록은 따로 저장해 주세요.'),linked);
                draw();
                protect(d,dirty);
            };
            function repeat() {
                const weeks=field('반복 주 수',{type:'number',value:4,min:1,max:12});
                const d=dialog('매주 같은 시각에 반복',caption('다음 주부터 1~12회 추가합니다. 각 회차의 참석 여부와 회의록은 따로 관리됩니다.'),
                    row(weeks,button('회차 추가',async()=>{
                        await api(url+'/repeat?weeks='+Number(weeks.value),'POST');
                        d.close();render();
                    })));
            }
            const match = String(m.id) === selected;
            const summary = el('summary',{},el('span',{},el('strong',{},m.title),
                caption((m.at.slice(0,4)===current.slice(0,4)?'':m.at.slice(0,4)+'년 ')+dayLabel(m.at.slice(0,10))+' · '+m.at.slice(11,16))),caption(names[my] || '응답 전'));
            const attendance = Object.entries(names).map(([value,name]) => {
                const choice = button(name,async()=>{
                    await api(url+'/attendance?answer='+value,'PUT');
                    activeMeeting = String(m.id);
                    render();
                }, my===value?'primary':'');
                choice.setAttribute('aria-pressed',String(my===value));
                return choice;
            });
            const card = el('details',{class:'studio-item meeting-item',open:match},summary,
                row(...attendance),caption(responses || '아직 응답이 없어요.'),
                row(button(m.manager?'회의록 · 일정 변경':'공동 회의록',edit),
                    link('더치페이','/account/payments?room='+encodeURIComponent(code)+'&meeting='+m.id),
                    m.manager && m.repeatable && button('매주 반복',repeat),
                    link('통화하러 가기','/chat/chatRoom?roomId='+encodeURIComponent(code))),
                related.length>0 && caption('남은 할 일 '+related.filter(t=>!t.done).length+'건'));
            card.addEventListener('toggle',()=>{
                if (!card.isConnected) return;
                if (card.open) activeMeeting = String(m.id);
                else if (String(m.id)===activeMeeting) activeMeeting = null;
            });
            return target(card,match);
        }
        const more = button('더 보기', load);
        async function load() {
            const batch = await api(path+'/meetings?page='+page);
            if (!page && selected && !batch.some(m=>String(m.id)===selected)) {
                try {rows.append(meeting(await api(path+'/meetings/'+encodeURIComponent(selected))));}
                catch(e){rows.append(target(item(caption(e.status===404?'해당 약속을 찾을 수 없어요.':e.message)),true));}
            }
            if (!page && !batch.length && !selected) rows.append(caption('채팅 투표를 약속으로 확정하면 여기에 표시됩니다.'));
            rows.append(...batch.filter(m=>!seen.has(m.id)).map(meeting));
            more.hidden = batch.length < 10;
            page++;
        }
        await load();
        return panel(row(title('모임 · 회의록'),caption('한국 시간 기준')), rows, more);
    }

    async function rooms() {
        const list=await api('/rooms');
        if(!list.length) return [roomTabs(null,'meetings'),empty('참여 중인 채팅방이 없어요.')];
        const missing=room!==null && !list.some(r=>r.id===room);
        if(room===null) room=list[0].id;
        const options=list.map(r=>[r.id,r.name]);
        if(missing) options.unshift(['','방을 선택해 주세요']);
        const pick=select('채팅방',options,room);
        const section = params.has('meeting') ? 'meetings' :
            params.has('task') || params.get('section')==='tasks' ? 'tasks' :
            params.get('section')==='manage' ? 'manage' : 'meetings';
        pick.onchange=()=>{if(pick.value) location.assign(roomLink(pick.value,'section',section));};
        if(missing) return [panel(title('이 채팅방에 참여하고 있지 않아요.'),pick)];
        const path='/rooms/'+encodeURIComponent(room);
        const data=await api(path);
        const change=async(...args)=>{await api(...args);render();};
        const header = el('div',{class:'room-heading'},pick,roomTabs(room,section));
        if (section === 'meetings') {
            const [meetings,polls] = await Promise.all([
                meetingPanel(path,room,data).catch(e=>panel(caption(e.message),button('다시 시도',render))),
                confirmPolls(path).catch(()=>caption('투표를 불러오지 못했어요.'))
            ]);
            return [header,polls,meetings].filter(Boolean);
        }
        if (section === 'manage') return [header,...roomSettings(path,data,change)];

        const selected=params.get('task');
        const tasks=data.tasks.map(t=>{
            const late=!t.done && t.due && t.due<current;
            const due=caption(t.assignee+' · '+(late?'기한 지남 · ':'')+(t.due||'기한 없음'));
            if(late) due.classList.add('overdue');
            const match = String(t.id) === selected;
            const description = el('span',{},el('strong',{},t.body),due);
            const status = caption(states[t.state]);
            if (!t.meetingId && !t.editable && !t.removable) {
                return target(el('div',{class:'studio-item task-info'},description,status),match);
            }
            return target(el('details',{class:'studio-item task-item',open:match},
                el('summary',{},description,status),
                row(t.editable && button(t.done?'다시 열기':'완료',()=>change('/tasks/'+t.id+'?done='+!t.done,'PUT')),
                    t.meetingId && link('회의록',roomLink(room,'meeting',t.meetingId)),
                    t.editable && button('수정',()=>taskEditor(path,data,t)),
                    t.removable && button('삭제',()=>{if(confirm('할 일을 삭제할까요?'))return change('/tasks/'+t.id,'DELETE');},'danger'))),
                match);
        });
        if(selected && !data.tasks.some(t=>String(t.id)===selected)) tasks.unshift(target(item(caption('해당 할 일이 없어요.')),true));
        const listPanel = panel(row(title('그룹 할 일'),button('새 할 일',()=>taskEditor(path,data),'primary')),
            ...tasks,!tasks.length && caption('배정된 할 일이 없어요.'));
        return [header,target(listPanel,!selected && params.get('section')==='tasks')];
    }

    function roomSettings(path,data,change) {
        const notice=field('공지 입력 · 비우면 해제',{value:data.announcement||'',maxlength:500,class:'studio-grow'});
        const name=id=>data.members.find(m=>m.id===id)?.name || '없음';
        const people=select('역할을 맡을 회원',data.members.map(m=>[m.id,m.name]));
        const roles=data.hostId || data.canDelegate ? panel(title('방장 '+name(data.hostId)+' · 부방장 '+name(data.deputyId)),
            data.canDelegate && row(people,button('방장 위임',()=>{
                if(confirm('방장 권한을 넘길까요?'))return change(path+'/roles','PUT',{role:'HOST',member:Number(people.value)});
            }),button('부방장 지정',()=>change(path+'/roles','PUT',{role:'DEPUTY',member:Number(people.value)})),
            data.deputyId && button('부방장 해제',()=>change(path+'/roles','PUT',{role:'DEPUTY',member:null})))):null;
        return [panel(title('방장 공지'),data.host ? row(notice,button('저장',()=>change(path+'/notice','PUT',{body:notice.value}))) :
                el('p',{},data.announcement||'등록된 공지가 없어요.')),
            panel(title('고정한 메시지'),...data.pins.map(p=>item(label(p.text),
                button('해제',()=>change('/pins/'+p.id+'?pinned=false','PUT')))),
                !data.pins.length&&caption('메시지 메뉴에서 고정할 수 있어요.')),roles].filter(Boolean);
    }

    async function muted() {
        const list=await api('/muted');
        return [panel(title('피드에서 숨긴 작성자'),caption('팔로우 상태는 그대로 유지해요.'),
            ...list.map(u=>item(label(u.name),button('다시 보기',async()=>{await api('/mute/'+u.id+'?mute=false','PUT');render();}))))];
    }

    const pages = {today, tasks, week, saved, month, focus, posts, notes, rooms, muted,
        folders, trash, chat, quiet, reports, ops:window.studyOps};
    const groups = [
        {main:'month', name:'일정 보기', links:{month:'월간', week:'주간'}},
        {main:'tasks', name:'할 일 보기', links:{tasks:'내 할 일', focus:'집중 타이머'}},
        {main:'folders', name:'보관함', links:{folders:'저장한 글', saved:'메시지', posts:'내 게시글', notes:'메모'}}
    ];

    async function render() {
        const revision=++generation;
        clearInterval(timer);
        const key=location.hash.slice(1);
        const tab=Object.hasOwn(pages,key)&&pages[key]?key:'today';
        const active = tab === 'trash' ? 'notes' : tab === 'chat' ? 'rooms' : tab;
        const group = groups.find(g => Object.hasOwn(g.links, active));
        document.querySelectorAll('#studio-nav a, .planner-more a').forEach(a=>{
            if (a.hash === '#' + (group?.main || active)) a.setAttribute('aria-current','page');
            else a.removeAttribute('aria-current');
        });
        const navigation = group ? [tabs(group.name, active, group.links)] : [];
        root.replaceChildren(...navigation,caption('불러오는 중…'));
        try {
            const nodes=await pages[tab](revision);
            if (generation===revision) {
                root.replaceChildren(...navigation,...nodes);
                root.querySelector('.studio-target')?.focus();
            }
        } catch(e) {
            if(generation===revision) root.replaceChildren(...navigation,panel(e.message,button('다시 시도',render)));
        }
    }
    window.addEventListener('hashchange',render);
    render();
})();
