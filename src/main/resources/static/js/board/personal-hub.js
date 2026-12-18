(() => {
    const hub = document.getElementById('personal-hub');
    if (!hub) return;

    const sources = ['/api/member/hub', '/api/studio/discover'];
    const results = hub.querySelector('[aria-live]');
    const form = hub.querySelector('form');
    const input = form.querySelector('input');
    let controller;
    const scope=hub.querySelector('#hub-scope');
    const settings=hub.querySelector('#hub-settings');
    const headings=['오늘 마감','기한이 지난 할 일','내 메시지에 온 답장','최근 편집한 메모','다가오는 약속','내 그룹 할 일','보던 영상'];
    let layout;
    if(settings) settings.onclick=async()=>{
        const {dialog,button,el,row,api,notify}=Study;
        try {
            const {order,hidden}=await api('/layout');
            const list=el('div');
            const visible=new Set(order.filter(i=>!hidden.includes(i)));
            function move(a,b) { [order[a],order[b]]=[order[b],order[a]]; draw(); }
            function draw() {
                list.replaceChildren(...order.map((id,i)=>row(el('label',{class:'studio-grow'},
                    el('input',{type:'checkbox',checked:visible.has(id),onchange:e=>e.target.checked?visible.add(id):visible.delete(id)}),
                    ' '+headings[id]),i>0&&button('위로',()=>move(i,i-1)),i<order.length-1&&button('아래로',()=>move(i,i+1)))));
            }
            draw();
            const d=dialog('홈 구성',list,button('저장',async()=>{
                const value={order,hidden:order.filter(i=>!visible.has(i))};
                await api('/layout','PUT',value);
                layout=value;d.close();form.reset();load('');
            },'primary'));
        } catch(e) {notify(e);}
    };

    function itemUrl({type, id, messageId}) {
        const key = encodeURIComponent(id);
        switch (type) {
            case 'DIARY': return '/diary/write?id=' + key;
            case 'MEMBER': return '/member/search/detail?id=' + key;
            case 'MEETING':
            case 'TASK': return '/studio?room=' + key + '&' + type.toLowerCase() + '=' + encodeURIComponent(messageId) + '#rooms';
            case 'ROOM': return '/studio?room=' + key + '#rooms';
            case 'VIDEO': return '/recommendation?id=' + key;
            case 'BOARD': return '/board/view?id=' + key;
            case 'MEMO': return '/memos?memoId=' + key;
            case 'CHAT':
                return '/chat/chatRoom?roomId=' + key + (messageId ? '&messageId=' + encodeURIComponent(messageId) : '');
            default: return '/todo?task=' + key + '&due=' + encodeURIComponent(type);
        }
    }

    function createLink(item) {
        const link = document.createElement('a');
        link.className = 'list-group-item list-group-item-action text-break';
        link.href = itemUrl(item);
        link.textContent = item.label;
        const caption = document.createElement('small');
        caption.className = 'd-block text-truncate opacity-75';
        caption.textContent = item.detail;
        link.append(caption);
        return link;
    }

    function createSection(section) {
        const block = document.createElement('section');
        block.className = 'col-12 col-md-6';
        const title = document.createElement('h2');
        title.className = 'h6';
        title.textContent = section.title;
        const list = document.createElement('div');
        list.className = 'list-group';
        list.append(...section.items.map(createLink));
        block.append(title, list);
        return block;
    }

    function render(responses, query) {
        const sections = responses.flatMap(part => part.status === 'fulfilled' ? part.value : []);
        let shown=sections;
        if(!query && layout) {
            const index=s=>headings.indexOf(s.title);
            shown=sections.filter(s=>!layout.hidden.includes(index(s)))
                .sort((a,b)=>layout.order.indexOf(index(a))-layout.order.indexOf(index(b)));
        }
        const content = shown.map(createSection);
        if (responses.some(part => part.status === 'rejected')) {
            content.unshift('일부 항목을 불러오지 못했습니다. 다시 시도해 주세요.');
        } else if (!content.length) {
            content.push(query ? '일치하는 기록이 없어요.' : '지금 이어서 할 작업이 없어요.');
        }
        results.replaceChildren(...content);
    }

    async function fetchSections(path, params, signal) {
        const response = await fetch(path + '?' + params, {signal, cache: 'no-store'});
        if (!response.ok) throw new Error('조회 실패 (' + response.status + ')');
        return response.json();
    }

    async function load(query = input.value.trim()) {
        if (!hub.open) return;
        controller?.abort();
        controller = new AbortController();
        const {signal} = controller;
        results.textContent = '불러오는 중…';
        try {
            const params = new URLSearchParams({query});
            const kind=query && scope?.value;
            const paths=!kind || kind==='ALL' ? sources : [sources[['SAVED','TODO','MEMO'].includes(kind)?0:1]];
            if(kind && kind!=='ALL') params.set('scope',kind);
            const preferences=!query && settings && !layout && window.Study ? Study.api('/layout').catch(()=>null) : null;
            const responses = await Promise.allSettled(paths.map(path => fetchSections(path, params, signal)));
            if(preferences && !signal.aborted) layout=await preferences;
            if (!signal.aborted) render(responses, query);
        } catch {
            if (!signal.aborted) results.textContent = '목록을 불러오지 못했어요. 잠시 후 다시 시도해 주세요.';
        }
    }

    function syncVisibility() {
        if (!hub.open) {
            controller?.abort();
            controller = null;
        } else if (!controller) {
            load();
        }
    }

    hub.addEventListener('toggle', syncVisibility);
    form.addEventListener('submit', event => {
        event.preventDefault();
        load();
    });
    form.addEventListener('reset', () => load(''));
    syncVisibility();
})();
