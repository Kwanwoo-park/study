(() => {
    const {api,button,el,row,panel,caption,field,notify,select}=Study;
    const drawer=document.getElementById('tools-drawer');
    const tools=document.getElementById('roof-tools');
    const container=document.getElementById('roof-extra');
    const path='/roof';
    const heading=text=>el('h3',{},text);
    // The legacy shop and quest API uses fixed item positions.
    const firstFurniture = 4;
    const bossQuest = 2;
    const furniture = () => [[0, '비우기'], ...data.shop.flatMap((item, index) =>
        item.owned && index >= firstFurniture ? [[index, item.icon]] : [])];
    const session = StudyClient.latestRead();
    let tab='quests';
    let visible=false;
    let furnishing=0;
    let data;
    async function change(action,index=0,slot=0,value='') {
        const result=await api(path,'POST',{action,index,slot,value});
        notify(result.message);
        await render();
    }
    function quests() {
        const badges = data.shop.slice(0, firstFurniture).flatMap((item, index) => item.owned
            ? [button(item.icon + (data.badge === item.icon ? ' 벗기' : ' 착용'), () => change('wear', index),
                data.badge === item.icon ? 'primary' : '')] : []);
        return panel(heading('오늘의 활동'),
            ...data.quests.filter((_, i) => i !== bossQuest).map(q => row(el('strong', {}, q.name),
                caption(q.ready || q.claimed ? '완료' : '진행 중'))),
            badges.length > 0 && heading('내 장식'), badges.length > 0 && row(badges),
            heading('내 칭호'), caption('첫 승, 10연승, 누적 출석, 여섯 속성 경험으로 칭호를 얻어요.'),
            row(data.titles.map(t => button(t, () => change('title', 0, 0, data.title === t ? '' : t),
                data.title === t ? 'primary' : ''))));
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
    function gathering(target,signal) {
        const tools=select('공동 정원 소품',furniture());
        const minutes=field('집중 시간(분)',{type:'number',min:5,max:90,value:25});
        const board=el('div'),info=el('div');
        let lastTiles,loading=false;
        async function changeTile(slot) {
            await api('/roof/common','PUT',{slot,decoration:Number(tools.value)});
            await refresh();
        }
        async function refresh() {
            if(signal.aborted || loading) return;
            loading=true;
            try {
                const stats=await api('/roof/common');
                if(signal.aborted) return;
                if(stats.tiles!==lastTiles) {
                    lastTiles=stats.tiles;
                    board.replaceChildren(el('div',{class:'roof-tiles'},[...lastTiles].map((value,slot)=>{
                        const b=button(value==='0'?'·':data.shop[Number(value)].icon,()=>changeTile(slot));
                        b.setAttribute('aria-label',(slot+1)+'번 칸 '+b.textContent);
                        return b;
                    })));
                }
                const joined=stats.participants.some(p=>p.mine);
                info.replaceChildren(heading('함께 집중 · '+stats.participants.length+'명'),
                    row(...stats.participants.map(p=>caption(p.name+' · '+p.until.slice(11,16)+'까지'))),
                    joined ? button('집중 중단',async()=>{await api('/focus','DELETE');await refresh();}):
                        row(minutes,button('함께 시작',async()=>{await api('/roof/study?minutes='+Number(minutes.value),'POST');await refresh();},'primary')),
                    heading('이번 주 공동 목표 · '+stats.weeklyMinutes+' / '+stats.goal+'분'),
                    el('progress',{value:stats.weeklyMinutes,max:stats.goal}),
                    caption(stats.weeklyMinutes>=stats.goal?'이번 주 목표를 달성했어요!':'월요일부터 끝까지 마친 옥상 집중 시간만 더해요.'));
            } finally {loading=false;}
        }
        target.append(panel(heading('함께 꾸미는 정원'),caption('빈칸에 내 소품을 놓아 보세요. 다른 회원의 소품은 바꿀 수 없어요.'),tools,board),
            panel(caption('시작하면 이름과 종료 시각이 옥상에 공개돼요. 작업실 타이머와 연동됩니다.'),info));
        const interval=setInterval(()=>refresh().catch(notify),10000);
        signal.addEventListener('abort',()=>clearInterval(interval),{once:true});
        return refresh();
    }

    function space() {
        const tools=select('배치할 소품',furniture(),furnishing);
        tools.onchange=()=>furnishing=Number(tools.value);
        const email=field('초대할 회원 이메일',{type:'email'});
        const visit=el('div'),entries=el('div');
        async function load() {
            const visitors=await api('/roof/guests');
            entries.replaceChildren(...visitors.map(g=>row(g.name,caption(StudyUI.stamp(g.at)),g.body||'방문',
                button('지우기',async()=>{await api('/roof/guests/'+g.id,'DELETE');await load();}))));
            if(!visitors.length) entries.append(caption('아직 방문 기록이 없어요.'));
        }
        load().catch(notify);
        return panel(row(heading('내 정원'),tools),caption('소품과 놓을 칸을 차례로 선택해 주세요.'),layout(data.tiles,true),
            row(email,button('초대',()=>change('invite',0,0,email.value)),button('초대 취소',()=>change('revoke',0,0,email.value))),
            heading('초대받은 정원'),row(data.visits.map(v=>button(v.name,async()=>{
                const url=path+'/visit/'+v.id;
                const garden=await api(url,'POST',{});
                const input=field('정원 주인에게 한마디',{maxlength:160});
                visit.replaceChildren(heading(garden.name+'의 정원'),layout(garden.tiles,false),
                    row(input,button('방명록 남기기',async()=>{
                        await api(url,'POST',{body:input.value});input.value='';notify('오늘의 방문 기록에 남겼어요.');
                    })));
            }))),caption('방문하면 주인에게 내 이름이 남아요. 하루 한 번 기록되며 방명록은 마지막 글로 갱신됩니다.'),visit,
            heading('최근 방문과 방명록'),entries);
    }
    function perform(event) {
        drawer.close();
        window.dispatchEvent(event);
    }
    async function render(next=tab) {
        if (!drawer.open) return;
        const signal = session.start();
        tab=next;
        const target=el('div');
        const name=heading('옥상 클럽');
        const tabs={quests:'내 활동',together:'공동 정원 · 집중',watch:'관전',space:'내 정원',cinema:'상영회'};
        const sections=el('div',{class:'roof-sections',role:'group','aria-label':'클럽 메뉴'},
            Object.entries(tabs).map(([key,text])=>{
                const choice=button(text,()=>{if(key!==tab) return render(key);},tab===key?'primary':'');
                choice.setAttribute('aria-pressed',String(tab===key));
                return choice;
            }));
        const gestures=el('div',{class:'roof-gestures',role:'group','aria-label':'동작과 사진'},
            [['wave','인사'],['clap','박수'],['sit','앉기'],['dance','춤']].map(([detail,label])=>
                button(label,()=>perform(new CustomEvent('roof-gesture',{detail})))),
            button('단체 사진',()=>perform(new Event('roof-photo'))));
        container.replaceChildren(name,sections,gestures,target);
        if (tab === 'watch') {
            const view = await import('../playground/watch.mjs?v=20261222');
            if (!signal.aborted) return view.watch(target, signal);
            return;
        }
        if(tab==='cinema') return window.openCinema(target,signal);
        const profile = await api(path);
        if (signal.aborted) return;
        data = profile;
        name.textContent='옥상 클럽 · Lv.' + data.level;
        if(tab==='together') return gathering(target,signal);
        target.append(tab === 'space' ? space() : quests());
    }
    function hideClub() {
        visible=false;
        session.cancel();
        container.replaceChildren();
    }
    tools.addEventListener('toolsvisibilitychange',event=>{
        if (event.detail===visible) return;
        if (!event.detail) return hideClub();
        visible=true;
        render().catch(notify);
    });
    // Close before the growth or wardrobe handler opens its own modal.
    tools.addEventListener('click',event=>{
        if (event.target.closest('button[aria-haspopup="dialog"]')) drawer.close();
    },true);
    window.addEventListener('pagehide',()=>{
        if (drawer.open) drawer.close();
        hideClub();
    });
    window.addEventListener('roof-ready',()=>api(path).catch(()=>{}));
    if (new URLSearchParams(location.search).get('club') === 'watch') {
        window.addEventListener('roof-ready', () => {
            tab = 'watch';
            if (drawer.open) render(tab).catch(notify);
            else document.querySelector('.tools-open').click();
        }, {once: true});
    }
})();
