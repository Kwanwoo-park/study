(() => {
    const {api,el,row,panel,button,caption,field,select,dialog,notify,clock} = Study;
    const screen = document.querySelector('.video-screen[data-video-id]');
    const id = Number(screen?.dataset.videoId);
    const catalog = document.querySelector('#video-discover');
    const params = new URLSearchParams(location.search);
    const embedded = params.get('embedded') === 'true';
    const watch = (key, at) => '/recommendation?id=' + key + '&embedded=' + embedded + (at == null ? '' : '&t=' + at);
    const progress = (cover, video) => {
        if (video.total && (video.elapsed || video.finished)) {
            cover.append(el('progress',{class:'video-progress',max:video.total,value:video.finished?video.total:video.elapsed,'aria-label':'시청 진행률'}));
        }
    };
    function card(v) {
        const cover = el('span',{class:'video-cover'});
        if (v.cover) cover.append(el('img',{alt:'',loading:'lazy',src:v.cover,referrerpolicy:'no-referrer'}));
        if (v.duration || v.total) cover.append(el('time',{class:'video-duration'},v.duration || clock(v.total)));
        progress(cover,v);
        return el('div',{},el('a',{class:'video-card',href:watch(v.id)},cover,el('strong',{},v.title)),
            caption([v.category, '♥ '+v.likes, '조회수 '+v.views+'회', v.finished?'시청 완료':v.elapsed?clock(v.elapsed)+'까지 봄':''].filter(Boolean).join(' · ')));
    }

    let current = 0;
    function attach(player) {
        if (!screen) return;
        let started = false, finished = false, lastTick = performance.now(), watched = 0, sending = false;
        const base = '/videos/'+id+'/progress';
        const stamp = document.getElementById('video-stamp');
        const saved = api('/videos?ids='+id).then(items => items[0]);
        async function save(leaving = false) {
            if (!started || sending && !leaving) return;
            const seconds = Math.min(60, Math.floor(watched));
            watched -= seconds;
            sending = true;
            try {
                await api(base,'PUT',{elapsed:current,duration:Math.floor(player.length() || 0),watched:seconds,finished},leaving);
            } catch { watched += seconds; }
            finally { sending = false; }
        }
        const tick = () => {
            const now = performance.now();
            if (player.playing()) {
                watched += Math.min(1.5,(now-lastTick)/1000);
                started = true;
                finished = false;
            }
            lastTick = now;
            const position = player.time();
            if (Number.isFinite(position)) current = Math.max(0,Math.floor(position));
            if (stamp) stamp.textContent = clock(current);
        };
        window.videoSeek = seconds => { player.seek(seconds); finished = false; };
        saved.then(video => {
            const at = params.has('t') ? Number(params.get('t')) : video && !video.finished ? video.elapsed : 0;
            if (at > 0 && at < 3600000 && current < 5) player.seek(at);
        }).catch(() => {});
        setInterval(tick, 1000);
        setInterval(() => { if (watched >= 1) save(); },10000);
        screen.addEventListener('video-stop', event => {
            tick();
            finished = event.detail === 'ended';
            if (watched >= 1 || finished) save();
        });
        window.addEventListener('pagehide', () => { tick(); if (started) save(true); });
        document.addEventListener('visibilitychange', () => { if (document.hidden && watched>=1) save(true); });
    }
    window.studyVideo = {attach};

    async function addToList(videoId) {
        const lists = await api('/playlists');
        const name = field('새 재생목록 이름',{maxlength:60});
        async function save(list) {
            if (list.tracks.includes(videoId)) return notify('이미 추가한 영상이에요.');
            await api('/playlists','POST',{...list,tracks:[...list.tracks,videoId]});
            d.close();
            notify('재생목록에 추가했어요.');
        }
        const d = dialog('재생목록에 추가',row(name,button('새로 만들기',()=>save({title:name.value,tracks:[]}),'primary')),
            ...lists.map(p=>row(button(p.title,()=>save(p)),caption(p.tracks.length+'편'))));
    }
    async function share(videoId) {
        const rooms = await api('/rooms');
        const at = videoId === id ? current : 0;
        const key = crypto.randomUUID?.();
        const d = dialog('채팅으로 공유 · '+clock(at), ...rooms.map(room => row(button(room.name,async () => {
            await api('/videos/'+videoId+'/share','POST',{at,room:room.id,messageId:key});
            d.close();
            notify('채팅방에 보냈어요.');
        }))));
        if (!rooms.length) d.append(caption('참여 중인 채팅방이 없습니다.'));
    }
    function buttons(v) {
        const label = () => (v.liked ? '♥ ' : '♡ ')+ v.likes;
        const like = button(label(),async b => {
            await api('/videos/'+v.id+'/like?liked='+!v.liked,'PUT');
            v.liked = !v.liked;
            v.likes += v.liked ? 1 : -1;
            b.textContent = label();
            b.setAttribute('aria-pressed',v.liked);
        });
        like.setAttribute('aria-label','좋아요');
        like.setAttribute('aria-pressed',v.liked);
        return row(like, button('＋ 목록',()=>addToList(v.id)),button('공유',()=>share(v.id)));
    }

    async function playerActions() {
        const target = document.getElementById('video-social');
        const comments = el('div');
        const input = field('이 장면에 댓글 남기기',{maxlength:500});
        const stamp = el('strong',{id:'video-stamp'},'0:00');
        let page=0;
        async function load() {
            const data = await api('/videos/'+id+'/comments?page='+page);
            if (!page) comments.replaceChildren();
            for (const c of data) {
                const jump = button(clock(c.at),()=>window.videoSeek ? window.videoSeek(c.at) : location.assign(watch(id,c.at)));
                const remove = c.removable && button('삭제',async () => {
                    if (!confirm('이 댓글을 삭제할까요?')) return;
                    await api('/comments/'+c.id,'DELETE'); page=0; await load();
                },'danger');
                comments.append(el('div',{class:'studio-line'},row(jump,el('strong',{},c.name),remove),c.body));
            }
            if (data.length===30) comments.append(button('댓글 더 보기',async b=>{page++;await load();b.remove();}));
        }
        const submit = button('등록',async () => {
            await api('/videos/'+id+'/comments','POST',{at:current,body:input.value});
            page=0; input.value=''; await load();
        },'primary');
        const bookmark=button('이 장면 기록',()=>{
            const at=Math.floor(current);
            const body=el('textarea',{'aria-label':'나만 볼 내용',class:'note-body',maxlength:8000});
            async function save(task) {
                await api('/videos/'+id+'/notes','POST',{at,body:body.value,task});
                d.close();notify(task?'개인 할 일에 추가했어요.':'내 메모에 저장했어요.');
            }
            const d=dialog('이 장면 기록 · '+clock(at),body,row(button('내 메모',()=>save(false),'primary'),
                button('개인 할 일',()=>save(true))),caption('할 일은 255자까지 기록할 수 있어요.'));
        });
        target.append(el('div',{id:'current-video-buttons'}),row(stamp,bookmark),row(input,submit),comments);
        input.onkeydown = e => { if (e.key==='Enter' && !e.isComposing) submit.click(); };
        await load();
    }
    async function decorate() {
        const covers = [...document.querySelectorAll('.video-card[data-id]')];
        const all = [...new Set([...covers.map(c=>Number(c.dataset.id)),id].filter(Boolean))];
        if (!all.length) return;
        const info = await api('/videos?ids='+all.join(','));
        for (const v of info) {
            const anchor = covers.find(c=>Number(c.dataset.id)===v.id);
            if (anchor) {
                progress(anchor.querySelector('.video-cover'),v);
                anchor.after(buttons(v));
            }
            if (v.id === id) document.getElementById('current-video-buttons')?.append(buttons(v));
        }
    }
    function library() {
        const area = el('div');
        const box = field('제목 검색',{type:'search'});
        const category = select('카테고리',[['','전체 카테고리']]);
        const order = select('정렬',[['latest','최신순'],['resume','이어서 보기'],['popular','좋아요순'],['liked','좋아요 한 영상'],['history','시청 기록']]);
        let page=0;
        async function load() {
            const history = order.value==='history';
            const data = await api('/videos?'+new URLSearchParams({query:box.value,category:category.value,mode:order.value,page}));
            const grid=el('div',{class:'studio-grid'});
            for (const v of data) {
                const tile=card(v);
                tile.append(buttons(v));
                if (history) tile.append(button('기록 삭제',async()=>{await api('/videos/history?id='+v.id,'DELETE');await load();}));
                grid.append(tile);
            }
            area.replaceChildren(row(el('strong',{},order.selectedOptions[0].textContent),
                history && button('전체 기록 삭제',async()=>{
                    if (!confirm('모든 시청 기록과 이어보기 위치를 삭제할까요?')) return;
                    await api('/videos/history','DELETE');page=0;await load();
                },'danger'),button('목록 닫기',()=>area.replaceChildren())),
                data.length?grid:caption('해당 영상이 없어요.'),
                row(page>0&&button('이전',()=>{page--;return load();}),data.length===24&&button('다음',()=>{page++;return load();})));
        }
        const search = button('조회',()=>{page=0;return load();},'primary');
        box.onkeydown=e=>{if(e.key==='Enter'&&!e.isComposing) search.click();};
        category.onchange=order.onchange=()=>search.click();
        async function playlist(p) {
            const data=p.tracks.length? await api('/videos?ids='+p.tracks.join(',')) : [];
            const list = el('div');
            async function move(i,n) {
                const tracks=data.map(v=>v.id);
                const key=tracks.splice(i,1)[0];
                if(n!==null) tracks.splice(i+n,0,key);
                await playlist(await api('/playlists','POST',{...p,tracks}));
            }
            data.forEach((v,i)=>list.append(row(el('a',{href:watch(v.id)},v.title),
                i>0&&button('↑',()=>move(i,-1)),i<data.length-1&&button('↓',()=>move(i,1)),button('빼기',()=>move(i,null)))));
            area.replaceChildren(row(el('strong',{},p.title),button('다시 목록으로',lists),button('목록 삭제',async()=>{
                if(confirm('재생목록을 삭제할까요?')) {await api('/playlists/'+p.id,'DELETE');await lists();}
            },'danger')),list);
        }
        async function lists() {
            const data=await api('/playlists');
            area.replaceChildren(row(el('strong',{},'내 재생목록'),button('닫기',()=>area.replaceChildren())),
                data.length?row(...data.map(p=>button(p.title+' · '+p.tracks.length+'편',()=>playlist(p)))):caption('영상의 ＋ 목록을 눌러 첫 재생목록을 만들어 보세요.'));
        }
        catalog.append(row(box,category,order,search,button('재생목록',lists)),area);
        api('/videos/categories').then(items=>items.forEach(c=>category.append(el('option',{value:c},c)))).catch(()=>{});
    }
    if (catalog) {
        library();
        if (screen) playerActions().catch(notify);
        decorate().catch(notify);
    }
    const stats=document.getElementById('video-stats');
    if (stats) {
        let page=0;
        async function draw() {
            const data=await api('/admin/video-stats?page='+page);
            stats.replaceChildren(el('h2',{},'영상별 시청 통계'),caption('기록을 남긴 회원 기준 · 평균은 회원별 누적 시청 시간'),
                ...data.map(v=>row(el('strong',{},v.title),caption(v.viewers+'명 · 평균 '+clock(v.averageSeconds)+' · 완료 '+v.completion+'%'))),
                row(page>0&&button('이전',()=>{page--;return draw();}),data.length===24&&button('다음',()=>{page++;return draw();})));
        }
        draw().catch(notify);
    }
})();
