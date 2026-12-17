(() => {
    const hub = document.getElementById('personal-hub');
    const results = hub.querySelector('[aria-live]');
    const form = hub.querySelector('form');
    const input = form.querySelector('input');
    let controller;

    function link({type, id, label, detail, messageId}) {
        const item = document.createElement('a');
        item.className = 'list-group-item list-group-item-action text-break';
        const key = encodeURIComponent(id);
        const urls = {VIDEO:'/recommendation?id='+key, BOARD: '/board/view?id=' + key, CHAT: '/chat/chatRoom?roomId=' + key + (messageId ? '&messageId=' + encodeURIComponent(messageId) : ''), MEMO: '/memos?memoId=' + key};
        item.href = urls[type] || '/todo?task=' + key + '&due=' + type;
        item.textContent = label;
        const caption = document.createElement('small');
        caption.className = 'd-block text-truncate opacity-75';
        caption.textContent = detail;
        item.append(caption);
        return item;
    }

    async function load(query) {
        controller?.abort();
        controller = new AbortController();
        results.textContent = '불러오는 중…';
        try {
            const response = await fetch('/api/member/hub?' + new URLSearchParams({query}), {signal: controller.signal, cache: 'no-store'});
            if (!response.ok) throw new Error();
            const sections = await response.json();
            if (!query) {
                try {
                    const videos = await fetch('/api/studio/videos?mode=resume', {signal: controller.signal});
                    if (videos.ok) {
                        const items = (await videos.json()).slice(0,4).map(v=>({type:'VIDEO',id:v.id,label:v.title,
                            detail:Math.floor(v.elapsed/60)+'분 '+v.elapsed%60+'초부터 이어보기'}));
                        if (items.length) sections.push({title:'보던 영상',items});
                    }
                } catch (error) { if (error.name==='AbortError') return; }
            }
            results.replaceChildren();
            if (!sections.length) results.textContent = query ? '일치하는 기록이 없어요.' : '지금 이어서 할 작업이 없어요.';
            for (const section of sections) {
                const block = document.createElement('section');
                block.className = 'col-12 col-md-6';
                const title = document.createElement('h2');
                title.className = 'h6';
                title.textContent = section.title;
                const list = document.createElement('div');
                list.className = 'list-group';
                list.append(...section.items.map(link));
                block.append(title, list);
                results.append(block);
            }
        } catch (error) {
            if (error.name !== 'AbortError') results.textContent = '목록을 불러오지 못했어요. 잠시 후 다시 시도해 주세요.';
        }
    }

    hub.addEventListener('toggle', () => { if (hub.open) load(input.value.trim()); });
    form.addEventListener('submit', event => { event.preventDefault(); load(input.value.trim()); });
    form.addEventListener('reset', () => load(''));
})();
