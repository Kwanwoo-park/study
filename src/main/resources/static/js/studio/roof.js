(() => {
    const {api,button,el,row,panel,caption,field,notify,select}=Study;
    const open=document.getElementById('roof-more');
    const container=document.getElementById('roof-extra');
    const path='/roof';
    const heading=text=>el('h3',{},text);
    let session;
    let tab='quests';
    let furnishing=0;
    let data;
    async function change(action,index=0,slot=0,value='') {
        const result=await api(path,'POST',{action,index,slot,value});
        notify(result.message);
        await render();
    }
    function quests() {
        return panel(heading('오늘의 퀘스트'), ...data.quests.map((q,i)=>{
            const claim=button(q.claimed?'수령 완료':q.ready?'보상 받기':'진행 중',()=>change('claim',i),q.ready?'primary':'');
            claim.disabled=q.claimed||!q.ready;
            return row(el('strong',{},q.name),caption(q.coins+' 코인'),claim);
        }),heading('내 칭호'),caption('첫 승 · 10연승 · 누적 출석 7일과 30일 · 여섯 속성 경험 · 보스 격파 · 물고기 수집을 달성해 보세요.'),
        row(data.titles.map(t=>button(t,()=>change('title',0,0,data.title===t?'':t),data.title===t?'primary':''))));
    }
    function shop() {
        return panel(heading('코인 상점'),caption('이름 옆 장식과 개인 공간 소품이에요. 게임에서 얻는 코인만 사용해요.'),
            row(data.shop.map((s,i)=>button(s.icon+' '+(s.owned?(i<4?data.badge===s.icon?'벗기':'착용':'배치하기'):s.cost+' 코인'),()=>{
                if(!s.owned) return change('buy',i);
                if(i<4) return change('wear',i);
                furnishing=i;
                return render('space');
            },data.badge===s.icon?'primary':''))));
    }
    function layout(tiles,editable) {
        return el('div',{class:'roof-tiles'},[...tiles].map((n,i)=>{
            const icon=n==='0'?'·':data.shop[Number(n)].icon;
            if(!editable) return el('span',{},icon);
            const tile=button(icon,()=>change(furnishing?'place':'clear',furnishing,i));
            tile.setAttribute('aria-label',(i+1)+'번 칸 '+icon);
            return tile;
        }));
    }
    function space() {
        const tools=select('배치할 소품',[[0,'비우기'],...data.shop.flatMap((s,i)=>s.owned&&i>=4?[[i,s.icon]]:[])],furnishing);
        tools.onchange=()=>furnishing=Number(tools.value);
        const email=field('초대할 회원 이메일',{type:'email'});
        const visit=el('div');
        return panel(row(heading('내 정원'),tools),caption('상점에서 소품을 구매하고 놓을 칸을 선택해 주세요.'),layout(data.tiles,true),
            row(email,button('초대',()=>change('invite',0,0,email.value)),button('초대 취소',()=>change('revoke',0,0,email.value))),
            heading('초대받은 정원'),row(data.visits.map(v=>button(v.name,async()=>{
                const garden=await api(path+'/visit/'+v.id);
                visit.replaceChildren(heading(garden.name+'의 정원'),layout(garden.tiles,false));
            }))),visit);
    }
    function fishing(signal) {
        const prompt=heading('연못 낚시');
        const cast=button('낚싯대 던지기',()=>change('cast'),'primary');
        const pull=button('낚아채기',()=>change('catch'));
        pull.hidden=true;
        if(data.biteIn) {
            cast.hidden=true;
            pull.hidden=false;
            prompt.textContent='🌊 찌를 지켜보세요…';
            const timer=setTimeout(()=>{
                prompt.textContent='🐟 지금! 낚아채세요!';
                pull.classList.add('primary');
                setTimeout(()=>{prompt.textContent='물고기가 달아났어요.';cast.hidden=false;pull.hidden=true;},3100);
            },Math.max(0,data.biteIn));
            signal.addEventListener('abort',()=>clearTimeout(timer),{once:true});
        }
        return panel(prompt,row(cast,pull),heading('도감 · '+data.catches+'마리 잡음'),row(data.fish.map(f=>caption('🐟 '+f))));
    }
    function boss(target,signal) {
        let busy=false;
        const bar=(name,value,max)=>el('div',{},name+' '+value+' / '+max,el('progress',{value,max}));
        async function update(turn) {
            if(signal.aborted||busy) return;
            busy=true;
            try {
                const game=await api(path+'/raid',turn?'POST':'GET',turn);
                const move=(name,action,level=1)=>{
                    const b=button(name+(game.level<level?' · Lv.'+level:''),()=>update({action,id:game.id,turn:game.turn}));
                    b.disabled=game.acted||game.level<level;
                    return b;
                };
                const playing=game.team>0&&!game.won&&game.turn<=25;
                target.replaceChildren(panel(heading('바람지기 · '+game.turn+'턴 · '+game.players+'명'),
                    bar('보스',game.health,240),bar('우리 팀',game.team,120),el('p',{},game.log),
                    caption((game.remaining?Math.ceil(game.remaining/1000)+'초 · ':'')+'한 턴에 각자 한 번 행동할 수 있어요. 세 번째 턴마다 강한 반격이 와요.'),
                    playing&&row(move('공격 24','strike'),move('방어 + 공격 10','shield'),move('번개 38','bolt',2),move('회복 32','heal',4)),
                    game.eligible&&button('승리 보상 받기',()=>update({action:'reward',id:game.id,turn:game.turn}),'primary')));
                if(turn?.action==='reward') render('quests');
            } catch(e) {notify(e); if(!turn) clearInterval(timer);}
            finally {busy=false;}
        }
        const timer=setInterval(()=>update(),2000);
        signal.addEventListener('abort',()=>clearInterval(timer),{once:true});
        update();
    }
    async function render(next=tab) {
        session?.abort();
        session=new AbortController();
        const {signal}=session;
        tab=next;
        const target=el('div');
        const name=heading('옥상 클럽');
        const tabs={quests:'퀘스트',season:'시즌',watch:'관전',raid:'협동 보스',fish:'낚시',shop:'상점',space:'내 정원',cinema:'상영회'};
        container.replaceChildren(row(name,...Object.entries(tabs).map(([key,text])=>
            button(text,()=>{if(key!==tab) return render(key);},tab===key?'primary':''))),target);
        if (tab === 'season' || tab === 'watch') {
            const view = await import('../playground/season.mjs?v=20261217-season');
            if (!signal.aborted) return view[next](target, signal);
            return;
        }
        if(tab==='cinema') return window.openCinema(target,signal);
        if(tab==='raid') return boss(target,signal);
        data=await api(path);
        if(signal.aborted) return;
        name.textContent='Lv.'+data.level+' · '+data.coins+' 코인';
        target.append(({quests,shop,space,fish:fishing})[tab](signal));
    }
    open.onclick=()=>{
        container.hidden=!container.hidden;
        open.setAttribute('aria-expanded',String(!container.hidden));
        if(container.hidden) {session?.abort();container.replaceChildren();}
        else render().catch(notify);
    };
    window.addEventListener('pagehide',()=>session?.abort());
    window.addEventListener('roof-ready',()=>api(path).catch(()=>{}));
    if (new URLSearchParams(location.search).get('club') === 'watch') {
        window.addEventListener('roof-ready', () => {
            tab = 'watch';
            if (container.hidden) open.click();
            else render(tab).catch(notify);
            container.scrollIntoView({block: 'nearest'});
        }, {once: true});
    }
})();
