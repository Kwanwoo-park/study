(() => {
    const {api, el, row, button, caption, field, select, dialog, notify, clock} = Study;
    const screen = document.querySelector('.video-screen[data-video-id]');
    const id = Number(screen?.dataset.videoId);
    const catalog = document.querySelector('#video-discover');
    const params = new URLSearchParams(location.search);
    const embedded = params.get('embedded') === 'true';
    const watch = (key, at) => '/recommendation?id=' + key + '&embedded=' + embedded + (at == null ? '' : '&t=' + at);
    function progress(cover, video) {
        if (!video.total || !(video.elapsed || video.finished)) return;
        cover.append(el('progress', {
            class: 'video-progress', max: video.total,
            value: video.finished ? video.total : video.elapsed,
            'aria-label': '시청 진행률'
        }));
    }

    function watchStatus(video) {
        if (video.finished) return '시청 완료';
        return video.elapsed ? clock(video.elapsed) + '까지 봄' : '';
    }

    function card(video) {
        const cover = el('span', {class: 'video-cover'});
        if (video.cover) {
            cover.append(el('img', {alt: '', loading: 'lazy', src: video.cover, referrerpolicy: 'no-referrer'}));
        }
        if (video.duration || video.total) {
            cover.append(el('time', {class: 'video-duration'}, video.duration || clock(video.total)));
        }
        progress(cover, video);
        const details = [video.category, '조회수 ' + video.views + '회', watchStatus(video)];
        const link = el('a', {class: 'video-card', href: watch(video.id)}, cover, el('strong', {}, video.title));
        return el('div', {}, link, caption(details.filter(Boolean).join(' · ')));
    }

    let current = 0, playback;
    const resume = screen && el('div',{'aria-live':'polite'});
    const second = value => /^\d+$/.test(value) && Number(value) < 3600000 ? Number(value) : null;
    function attach(player) {
        if (!screen) return;
        let active = player.playing?.() === true, started = active, finished = false;
        let lastTick = performance.now(), watched = 0, sending = false, pending = false;
        const base = '/videos/'+id+'/progress';
        const stamp = document.getElementById('video-stamp');
        let resolved = false;
        function choose(at) {
            resolved = true;
            resume.replaceChildren();
            if (at != null) {
                current = at;
                player.seek(at);
                if (stamp) stamp.textContent = clock(at);
            }
        }
        playback = {choose, player};
        async function restore() {
            resume.replaceChildren(caption('이어볼 위치를 확인하고 있어요.'),button('현재 위치 유지',()=>choose(null)));
            try {
                const [video] = await api('/videos?ids='+id);
                if (resolved) return;
                const at = video && !video.finished ? second(video.elapsed) : null;
                if (!at || video.total && at >= video.total) choose(null);
                else if (player.time() >= 5) resume.replaceChildren(row(
                    button(clock(at)+'부터 이어보기',()=>choose(at)), button('현재 위치 유지',()=>choose(null))));
                else choose(at);
            } catch {
                if (!resolved) resume.replaceChildren(caption('이어볼 위치를 불러오지 못했어요.'),
                    row(button('다시 시도',restore),button('처음부터 재생',()=>{ choose(0); return player.play(); }),
                        button('현재 위치 유지',()=>choose(null))));
            }
        }
        const explicit = second(params.get('t'));
        if (explicit != null) choose(explicit);
        else restore();
        async function save(leaving = false) {
            if (!resolved || !started) return;
            if (sending && !leaving) { pending = true; return; }
            const seconds = Math.min(60, Math.floor(watched));
            watched -= seconds;
            sending = true;
            try {
                await api(base,'PUT',{elapsed:current,duration:Math.floor(player.length() || 0),watched:seconds,finished},leaving);
            } catch { watched += seconds; }
            finally {
                sending = false;
                if (pending) { pending = false; save(); }
            }
        }
        const tick = () => {
            const now = performance.now();
            if (active) watched += Math.min(1.5,(now-lastTick)/1000);
            active = player.playing();
            if (active) {
                started = true;
                finished = false;
            }
            lastTick = now;
            const position = player.time();
            if (Number.isFinite(position)) current = Math.max(0,Math.floor(position));
            if (stamp) stamp.textContent = clock(current);
        };
        setInterval(tick, 1000);
        setInterval(() => { if (watched >= 1) save(); },10000);
        screen.addEventListener('video-playing', tick);
        screen.addEventListener('video-stop', event => {
            tick();
            finished = event.detail === 'ended';
            save();
        });
        window.addEventListener('pagehide', () => { tick(); if (started) save(true); });
        document.addEventListener('visibilitychange', () => { if (document.hidden) { tick(); save(true); } });
    }
    window.studyVideo = {attach};

    function sceneTime() {
        const input = field('장면 시각 (초)',{type:'number',value:current,min:0,max:3599999,step:1});
        function read() {
            const at = second(input.value);
            const duration = Math.floor(playback?.player.length() || 0);
            if (at == null || duration > 0 && at > duration) throw Error('영상 길이 안에서 초 단위로 입력해 주세요.');
            return at;
        }
        const controls = row(el('label',{},'장면 시각 (초) ', input),
            button('현재 시점',()=>{ input.value = current; }),
            button('이 시점 재생',()=>{
                if (!playback) throw Error('플레이어가 준비되지 않았어요.');
                playback.choose(read());
                return playback.player.play();
            }));
        return {controls,read};
    }
    async function share() {
        const time = sceneTime();
        const rooms = await api('/rooms');
        const keys = new Map();
        const d = dialog('채팅으로 공유',time.controls, ...rooms.map(room => row(button(room.name,async () => {
            const at = time.read();
            if (!confirm(room.name+'에 '+clock(at)+'부터 시작하는 영상을 보낼까요?')) return;
            const key = room.id + ':' + at;
            if (!keys.has(key)) keys.set(key,crypto.randomUUID?.());
            await api('/videos/'+id+'/share','POST',{at,room:room.id,messageId:keys.get(key)});
            d.close();
            notify('채팅방에 보냈어요.');
        }))));
        if (!rooms.length) d.append(caption('참여 중인 채팅방이 없습니다.'));
    }
    function playerActions() {
        const target = document.getElementById('video-social');
        const stamp = el('strong',{id:'video-stamp'},'0:00');
        const bookmark=button('이 장면 기록',()=>{
            const time = sceneTime();
            const body=el('textarea',{'aria-label':'나만 볼 내용',class:'note-body',maxlength:8000});
            async function save(task) {
                if (!body.value.trim() || task && body.value.trim().length > 255) throw Error('내용과 글자 수를 확인해 주세요.');
                await api('/videos/'+id+'/notes','POST',{at:time.read(),body:body.value.trim(),task});
                d.close();notify(task?'개인 할 일에 추가했어요.':'내 메모에 저장했어요.');
            }
            const d=dialog('이 장면 기록',time.controls,body,row(button('내 메모',()=>save(false),'primary'),
                button('개인 할 일',()=>save(true))),caption('할 일은 255자까지 기록할 수 있어요.'));
        });
        target.append(resume,row(stamp, bookmark, button('채팅 공유',share)));
    }
    async function decorate() {
        const covers = [...document.querySelectorAll('.video-card[data-id]')];
        const all = covers.map(c => Number(c.dataset.id)).filter(Boolean);
        if (!all.length) return;
        const info = await api('/videos?ids='+all.join(','));
        for (const v of info) {
            const anchor = covers.find(c=>Number(c.dataset.id)===v.id);
            if (anchor) progress(anchor.querySelector('.video-cover'), v);
        }
    }
    function library() {
        const area = document.getElementById('video-results');
        const box = field('제목 검색',{type:'search'});
        const category = select('카테고리',[['','전체 카테고리']]);
        const order = select('정렬',[['latest','최신순'],['resume','이어서 보기'],['history','시청 기록']]);
        let page=0;
        async function load() {
            const history = order.value==='history';
            const data = await api('/videos?'+new URLSearchParams({query:box.value,category:category.value,mode:order.value,page}));
            const grid=el('div',{class:'studio-grid'});
            for (const v of data) {
                const tile=card(v);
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
        const search = button('조회', async () => {
            page = 0;
            await load();
            catalog.closest('dialog[open]')?.close();
            area.scrollIntoView({block:'nearest'});
        }, 'primary');
        box.onkeydown=e=>{if(e.key==='Enter'&&!e.isComposing) search.click();};
        category.onchange=order.onchange=()=>search.click();
        catalog.append(box, category, order, search);
        api('/videos/categories').then(items=>items.forEach(c=>category.append(el('option',{value:c},c)))).catch(()=>{});
    }
    if (catalog) {
        library();
        if (screen) playerActions();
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
