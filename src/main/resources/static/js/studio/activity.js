(() => {
    const {api,el,field,row,panel,select,button,dialog,caption,notify}=window.Study;
    const link=(name,href)=>el('a',{class:'studio-btn',href},name);
    const h=name=>el('h2',{},name);
    const localDay=()=>new Date(Date.now()+9*3600000).toISOString().slice(0,10);
    const codeFormat=/^[\da-f]{8}(?:-[\da-f]{4}){3}-[\da-f]{12}$/i;
    const scopes={PRIVATE:'개인',ROOM:'채팅방',LINK:'링크 초대'};
    function metrics(...values) {
        return el('div',{class:'activity-metrics'},values.map(([label,value])=>
            el('div',{},caption(label),el('strong',{},value))));
    }

    function heatmap(data,personal,filter='all') {
        const byDay=new Map(data.days.map(d=>[d.date,d]));
        const cells=el('div',{class:'activity-grid'});
        const scroll=el('div',{class:'activity-scroll',tabindex:0,'aria-label':'최근 365일 활동 기록'});
        const selected=caption('');
        selected.setAttribute('aria-live','polite');
        const labels=el('div',{class:'activity-months'});
        const start=Date.parse(data.start);
        const offset=(new Date(start).getUTCDay()+6)%7;
        const legend=el('div',{class:'activity-legend'},'적음');
        for (let level=0;level<5;level++) legend.append(el('i',{'data-level':level}));
        legend.append('많음');
        let lastMonth='';
        for (let i=0; i<365; i++) {
            const day=new Date(start+i*86400000).toISOString().slice(0,10);
            const col=Math.floor((offset+i)/7)+1;
            if (lastMonth!==day.slice(0,7) && i<=352) {
                lastMonth=day.slice(0,7);
                if (i>0 || Number(day.slice(-2))<=12) labels.append(el('span',{style:'grid-column:'+col},Number(day.slice(5,7))+'월'));
            }
            const d=byDay.get(day), count=d?.count||0;
            const text=day+' · '+(personal?'인증 '+(d?.checks||0)+' · 할 일 '+(d?.tasks||0)+' · 글 '+(d?.posts||0)+' · 집중 '+(d?.focus||0):'인증 '+count+'회');
            const show=()=>{ selected.textContent=text; };
            const cell=el('button',{type:'button','data-level':Math.min(4,count),title:text,'aria-label':text,
                style:'grid-area:'+((offset+i)%7+1)+' / '+col,tabindex:i===364?0:-1,
                onfocus:show,onclick:async()=>{
                    show();
                    if (!personal) return;
                    try {
                        const events=await api('/activity/'+day+'?type='+filter);
                        dialog(day+' 활동',...events.map(x=>row(caption(x.type),x.url?link(x.title,x.url):x.title)),
                            !events.length && caption('활동이 없는 날이에요.'));
                    } catch(e) {notify(e);}
                },onmouseenter:show});
            cell.onkeydown=e=>{
                const delta={ArrowRight:7,ArrowLeft:-7,ArrowUp:-1,ArrowDown:1}[e.key];
                if (!delta) return;
                e.preventDefault();
                const next=cells.children[i+delta];
                if (next) {cell.tabIndex=-1;next.tabIndex=0;next.focus();}
            };
            cells.append(cell);
            if (i===364) show();
        }
        scroll.append(labels,cells);
        window.requestAnimationFrame?.(()=>{scroll.scrollLeft=scroll.scrollWidth;});
        return el('div',{class:'activity-history'},
            row(h(personal?'내 활동 · 365일':'챌린지 인증 · 365일'),legend),
            metrics(['활동한 날',data.activeDays+'일'],['현재 연속',data.streak.current+'일'],['최장 연속',data.streak.longest+'일'],['전체',data.total+'회']),
            scroll,selected);
    }

    async function activity() {
        const filter=select('활동 종류',[['all','전체 활동'],['checks','인증'],['tasks','할 일'],['posts','게시글'],['focus','집중']]);
        const chart=el('div',{},heatmap(await api('/activity'),true));
        filter.onchange=async()=>{
            const type=filter.value;
            try {
                const data=await api('/activity?type='+type);
                if (type===filter.value) chart.replaceChildren(heatmap(data,true,type));
            } catch(e) {notify(e);}
        };
        return [panel(row(filter,caption('날짜를 누르면 활동 내역을 확인할 수 있어요.')),chart,
            caption('한국 시간 기준 · 챌린지 인증, 완료한 할 일, 게시글, 집중 세션을 집계해요.'),
            row(link('챌린지 열기','#challenges')))];
    }

    function choosePost(onPick) {
        const search=field('내 게시글 검색',{type:'search',maxlength:80});
        const list=el('div');
        const d=dialog('내 게시글',row(search,button('검색',()=>load(0))),list);
        let seq=0;
        async function load(page) {
            const id=++seq;
            const posts=await api('/profile/posts?'+new URLSearchParams({q:search.value,page}));
            if(id!==seq)return;
            list.replaceChildren(...posts.map(x=>row(button('#'+x.key+' · '+x.title,()=>{onPick(x);d.close();}))),
                row(page>0&&button('이전',()=>load(page-1)),!posts.length&&caption('게시글이 없어요.'),
                    posts.length===50&&button('다음',()=>load(page+1))));
        }
        load(0).catch(notify);
    }

    async function createChallenge() {
        const rooms=await api('/rooms');
        const title=field('챌린지 이름',{maxlength:80,class:'studio-grow'});
        const goal=el('textarea',{'aria-label':'인증 방법',rows:3,maxlength:240,placeholder:'매일 실천할 일과 인증 방법'});
        const start=field('시작일',{type:'date',min:localDay(),value:localDay()});
        const days=field('기간',{type:'number',min:1,max:365,value:30});
        const week=Array.from('월화수목금토일',day=>el('input',{type:'checkbox',checked:true,'aria-label':day+'요일'}));
        const scope=select('참여 범위',[['','나만 보기'],['link','링크로 초대'],...rooms.map(r=>['room/'+r.id,'채팅방 · '+r.name])]);
        const d=dialog('새 챌린지',row(title),row(goal),row(el('label',{},'시작일 ',start),el('label',{},'기간 ',days,'일')),
            row(...week.map((box,i)=>el('label',{},box,'월화수목금토일'[i]))),
            row(scope),caption('공동 챌린지에는 참여자 이름, 달성 일수와 오늘의 인증이 표시돼요.'),
            button('시작하기',async()=>{
                if (!Number.isInteger(Number(days.value)) || !start.value) throw Error('날짜와 기간을 확인해 주세요.');
                const result=await api('/challenges','POST',{title:title.value,goal:goal.value,start:start.value,
                    weekdays:week.map((x,i)=>x.checked?i+1:'').join(''),days:Number(days.value),room:scope.value.startsWith('room/')?scope.value.slice(5):null,linkOpen:scope.value==='link'});
                d.close(); location.hash='challenges/'+result.code;
            },'primary'));
        goal.style.width='100%';
    }

    async function challenges(refresh) {
        const code=location.hash.split('/')[1];
        if (!code) {
            const list=await api('/challenges');
            const cards=list.map(c=>el('a',{class:'studio-pick',href:'#challenges/'+c.code},
                caption(scopes[c.scope]+' · '+c.days+'일'),el('strong',{},c.title),
                caption(c.ended?'종료':!c.joined?'참여 가능':c.today?'오늘 인증 완료':c.canCheck?'오늘 인증하기 →':c.starts>localDay()?c.starts+' 시작':'오늘은 쉬는 날')));
            return [row(h('챌린지'),link('활동 히트맵','#activity'),button('＋ 만들기',createChallenge,'primary')),
                cards.length?el('div',{class:'studio-picks'},cards):panel('매일 이어갈 작은 목표를 정해 보세요. 개인으로 시작하거나 함께할 사람을 초대할 수 있어요.')];
        }
        if (!codeFormat.test(code)) return [link('챌린지 목록','#challenges')];
        const path='/challenges/'+code;
        const detail=await api(path);
        const {challenge:c,history,people,streak}=detail;
        const change=async(sub,data)=>{await api(path+sub,'PUT',data);await refresh();};
        const today=history.find(x=>x.day===detail.today);
        const note=field('오늘의 한 줄 · 선택',{class:'studio-grow',value:today?.note||'',maxlength:160});
        const board=field('내 게시글 번호 · 선택',{type:'number',min:1,value:today?.boardId||''});
        const invite=button('초대 링크 복사',async()=>{
            const url=location.origin+'/studio#challenges/'+code;
            try {await navigator.clipboard.writeText(url); notify('초대 링크를 복사했어요.');}
            catch {const value=field('초대 링크',{value:url,readonly:true});dialog('초대 링크',value);value.select();}
        });
        const rotate=button('초대 링크 재발급',async()=>{
            if(!confirm('이전 링크와 게시글의 초대를 만료할까요? 참여 기록은 유지돼요.'))return;
            const result=await api(path+'/invite','PUT');
            location.hash='challenges/'+result.code;
        });
        const nodes=[row(link('← 챌린지','#challenges'),c.scope==='LINK' && !c.ended && invite,c.owner&&c.scope==='LINK'&&!c.ended&&rotate,
            detail.room && link('채팅방','/chat/chatRoom?roomId='+encodeURIComponent(detail.room))),
            panel(caption(scopes[c.scope]+' · '+c.starts+' ~ '+c.ends),h(c.title),el('p',{},c.goal),
                caption('인증 요일 · '+[...(c.weekdays||'1234567')].map(n=>'월화수목금토일'[Number(n)-1]).join(' ')),
                c.ended && caption(c.joined?'최종 달성률 '+Math.round(history.length*100/c.days)+'%':'종료된 챌린지예요.'),
                c.joined && metrics(['나의 인증',history.length+' / '+c.days],['현재 연속',streak.current+'일'],['최장 연속',streak.longest+'일']),
                c.joined && el('progress',{max:c.days,value:history.length,'aria-label':'챌린지 진행률'}))];
        if (!c.joined && !c.ended) nodes.push(panel('참여하면 이름과 진행 상황, 오늘의 인증 내용을 다른 참여자가 볼 수 있어요.',
            row(button('참여하기',()=>change('/participation',{join:true}),'primary'))));
        if (c.canCheck) nodes.push(panel(h(c.today?'오늘 인증 완료':'오늘의 인증'),row(note,board,button('내 글에서 선택',()=>choosePost(x=>{board.value=x.key;}))),
            c.scope!=='PRIVATE' && caption('오늘의 한 줄은 참여자에게 보여요. 게시글은 열람 권한이 있는 사람만 열 수 있어요.'),
            row(button(c.today?'인증 수정':'인증하기',()=>change('/today',{done:true,note:note.value,boardId:Number(board.value)||null}),'primary'),
                c.today && button('인증 취소',()=>change('/today',{done:false})))));
        if (c.joined && !c.ended) {
            const alarm=field('미인증 알림',{type:'time',value:detail.remindTime||''});
            nodes.push(panel(row(el('label',{},'미인증 알림 · 한국 시간 ',alarm),
                button('알림 저장',()=>change('/reminder',{time:alarm.value||null})),
                detail.remindTime&&button('알림 끄기',()=>change('/reminder',{time:null})))));
        }
        if (!c.ended && (c.canClose??c.owner) && !c.joined) nodes.push(button('챌린지 종료',()=>{
            if(confirm('모든 참여자의 인증을 종료할까요?')) return change('/close');
        },'danger'));
        if (c.joined && c.scope!=='PRIVATE') {
            const group=panel();
            let seq=0;
            async function page(n,data) {
                const id=++seq;
                const d=data||await api(path+'?page='+n);
                if(seq!==id)return;
                const total=d.peopleCount??d.people.length;
                group.replaceChildren(h('함께하는 사람 · '+total),
                    ...d.people.map(p=>el('div',{class:'studio-line'},row(el('strong',{},p.name),caption(p.count+'회 · '+p.streak+'일 연속'),
                        p.today && caption('오늘 완료')),p.note,p.boardId && link('인증 글','/board/view?id='+p.boardId))),
                    row(n>0&&button('이전',()=>page(n-1)),total>(n+1)*20&&button('다음',()=>page(n+1))));
            }
            await page(0,detail);
            nodes.push(group);
        }
        if (c.joined) nodes.push(panel(h('내 인증 기록'),...history.map(x=>row(caption(x.day),x.note||'완료',
            x.boardId && link('게시글','/board/view?id='+x.boardId))),!history.length && caption('첫 인증을 기다리고 있어요.')),
            row((c.canClose??c.owner) && !c.ended && button('챌린지 종료',()=>{if(confirm('참여자 전원의 인증을 종료할까요? 기존 기록은 남아요.'))return change('/close');},'danger'),
                !c.owner && button('나가기',async()=>{
                    if (confirm('참여자 목록에서 나갈까요?')) {await api(path+'/participation','PUT',{join:false});location.hash='challenges';}
                })));
        return nodes;
    }

    window.StudyActivity={challenges,activity,heatmap};
})();
