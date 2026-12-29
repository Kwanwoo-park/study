(() => {
    const {api,button,el,row,panel,caption,field,notify,clock}=Study;
    const path='/roof/cinema';
    const scripts=new Map();
    function sdk(provider) {
        if(!scripts.has(provider)) scripts.set(provider,new Promise((resolve,reject)=>{
            const yt=provider==='YouTube';
            if(yt) window.onYouTubeIframeAPIReady=resolve;
            const src=yt?'https://www.youtube.com/iframe_api':'https://player.vimeo.com/api/player.js';
            const script=el('script',{src});
            if(!yt) script.onload=resolve;
            script.onerror=()=>{scripts.delete(provider);reject(Error('영상 플레이어를 불러올 수 없어요.'));};
            document.head.append(script);
        }));
        return scripts.get(provider);
    }

    async function mount(container,film) {
        const frame=film.frame ? el('iframe',{src:film.frame,title:film.name,allow:'autoplay; fullscreen; encrypted-media',allowfullscreen:true}) :
            el('video',{src:film.file,controls:true,playsinline:true,preload:'metadata'});
        container.replaceChildren(frame);
        if(!film.frame) return {
            time:()=>frame.currentTime, playing:()=>!frame.paused, buffering:()=>frame.readyState < 3,
            seek:s=>{frame.currentTime=s;},
            play:()=>frame.play(),pause:()=>frame.pause(),destroy:()=>frame.pause()
        };
        await sdk(film.provider);
        if(!frame.isConnected) return;
        if(film.provider==='YouTube') {
            const player=await new Promise((resolve,reject)=>{
                const timeout=setTimeout(()=>reject(Error('동영상 연결 시간이 초과됐어요.')),15000);
                new YT.Player(frame,{host:'https://www.youtube-nocookie.com',events:{
                    onReady:e=>{clearTimeout(timeout);resolve(e.target);},
                    onError:()=>{clearTimeout(timeout);reject(Error('재생할 수 없는 영상입니다.'));}
                }});
            });
            return {time:()=>player.getCurrentTime(),playing:()=>[1,3].includes(player.getPlayerState()),
                buffering:()=>player.getPlayerState()===3,
                seek:s=>player.seekTo(s,true),play:()=>player.playVideo(),pause:()=>player.pauseVideo(),destroy:()=>player.destroy()};
        }
        const player=new Vimeo.Player(frame);
        let buffering=false;
        player.on('bufferstart',()=>{buffering=true;});
        player.on('bufferend',()=>{buffering=false;});
        await player.ready();
        return {time:()=>player.getCurrentTime(),playing:async()=>!await player.getPaused(),
            buffering:()=>buffering,seek:s=>player.setCurrentTime(s),
            play:()=>player.play(),pause:()=>player.pause(),destroy:()=>player.destroy()};
    }

    window.openCinema = (container,signal) => {
        const screen=el('div',{class:'roof-screen'});
        const status=el('h3');
        const controls=row();
        const query=field('추천 영상 검색');
        const catalog=el('div',{class:'studio-row'});
        const votes=el('div');
        const seek=field('이동할 초',{type:'number',min:0,max:604800});
        const sync=button('재생 참여',()=>player?.play());
        const tools=panel(status,screen,controls,votes);
        container.replaceChildren(tools,panel(row(query,button('영상 찾기',search)),catalog));
        let player,state,revision=-1,busy=false;
        let list=[];
        async function send(action,video=0,position=0) {
            const command={action,video,position,revision:state.revision};
            return api(path,'POST',command,action==='stop');
        }
        async function command(action,video=0,at) {
            if(!state || busy) return;
            busy=true;
            try {
                if(action==='play') await player?.play();
                if(action==='pause') await player?.pause();
                if(at!=null) await player?.seek(at);
                await draw(await send(action,video,at??(await player?.time())??0));
            } finally { busy=false; }
        }
        async function search() {
            list=await api('/videos?query='+encodeURIComponent(query.value));
            choices();
        }
        function choices() {
            if(!state) return;
            const action=state.film?'vote':'select';
            catalog.replaceChildren(...list.filter(f=>f.id!==state.film?.id).map(f=>
                button((action==='vote'?'투표 · ':'상영 · ')+f.title,()=>command(action,f.id),state.choice===f.id?'primary':'')));
            if(!catalog.children.length) catalog.append(caption('다른 추천 영상이 없어요.'));
        }
        async function draw(next) {
            if(signal.aborted) return;
            const previous=state;
            state=next;
            if(revision!==state.revision) {
                revision=state.revision;
                player?.destroy();
                player=null;
                screen.replaceChildren();
                controls.replaceChildren();
                screen.hidden=!state.film;
                if(state.film) {
                    controls.append(sync);
                    if(state.host) controls.replaceChildren(button('재생',()=>command('play'),'primary'),
                        button('일시정지',()=>command('pause')),seek,button('초 이동',()=>command('sync',0,Number(seek.value))),
                        button('투표 1위 상영',()=>command('next')),button('상영 종료',()=>command('stop'),'danger'));
                    const token=revision;
                    mount(screen,state.film).then(p=>{
                        if(signal.aborted || token!==revision) p?.destroy();
                        else {player=p;align().catch(()=>{});}
                    }).catch(notify);
                }
                choices();
            }
            status.textContent=!state.film?'영상을 선택해 상영회를 열어 보세요.':
                (state.host?'방장 · ':'함께 보기 · ')+state.film.name+' · '+clock(state.position)+(state.playing?' 재생 중':' 멈춤');
            votes.textContent=state.votes.map(v=>v.name+' '+v.count+'표').join(' / ');
            if(previous?.choice!==state.choice) choices();
            if(!state.host) await align().catch(()=>{sync.hidden=false;});
        }
        async function align() {
            if(!player || !state.film) return;
            const offset=state.position-(await player.time());
            if(Math.abs(offset)>1.6) await player.seek(state.position);
            if(state.playing && !await player.playing()) await player.play();
            if(!state.playing && await player.playing()) await player.pause();
        }
        async function poll() {
            if(busy || signal.aborted) return;
            busy=true;
            try {
                if(state?.host && player) {
                    // Freeze the room clock during buffering without pausing the host's player.
                    const active=await player.playing() && !player.buffering();
                    await draw(await send(active===state.playing?'sync':active?'play':'pause',0,await player.time()));
                } else await draw(await api(path));
            } catch(e) { status.textContent=e.message;state=null;revision=-1; }
            finally {busy=false;}
        }
        const timer=setInterval(poll,2500);
        signal.addEventListener('abort',()=>{
            clearInterval(timer);
            if(state?.host) send('stop').catch(()=>{});
            player?.destroy();
        },{once:true});
        poll();search().catch(notify);
    };
})();
