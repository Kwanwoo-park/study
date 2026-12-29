(() => {
    const box = document.getElementById('search-memory');
    const form = document.getElementById('search-form');
    if (!box || !['ALL','BOARD'].includes(form.elements.scope.value)) return;
    const query = form.elements.query;
    const path = '/api/activity/history';
    const note = document.getElementById('memory-status');
    const toggle = document.getElementById('memory-enabled');
    const clear = document.getElementById('memory-clear');
    const termLink = (term, label = term) => {
        const link = document.createElement('a');
        link.href = '/search?' + new URLSearchParams({scope:'BOARD', query:term});
        link.textContent = label;
        return link;
    };
    function show(id, nodes) {
        const list = document.getElementById(id);
        list.replaceChildren(...nodes);
        list.parentElement.hidden = !nodes.length;
    }
    async function refresh(action, term) {
        clear.disabled = toggle.disabled = true;
        try {
            const options = action ? {method:'POST', headers:{'Content-Type':'application/json'},
                body:JSON.stringify({action, query:term})} : {};
            const response = await fetch(path, {...options,cache:'no-store'});
            if (!response.ok) throw Error();
            const data = await response.json();
            if (!data.available) throw Error();
            show('popular-terms', data.popular.map(({term,yesterday}, i) => {
                const move = yesterday == null ? '신규' : yesterday === i+1 ? '' :
                    (yesterday > i+1 ? '상승 ' : '하락 ') + Math.abs(yesterday-i-1);
                return termLink(term, (i+1)+'. '+term+' '+move);
            }));
            show('recent-terms', data.searches.map(term => termLink(term)));
            show('recent-posts', data.posts.map(post => {
                const link = document.createElement('a');
                link.href = '/board/view?id=' + encodeURIComponent(post.boardId);
                link.textContent = post.author+' · '+(post.text || '사진 게시글');
                return link;
            }));
            toggle.checked = data.enabled;
            clear.hidden = !data.enabled;
            clear.disabled = toggle.disabled = false;
            note.textContent = action === 'CLEAR' ? '기록을 삭제했습니다.' : '';
        } catch {
            for (const id of ['popular-terms','recent-terms','recent-posts']) show(id,[]);
            note.textContent = '기록을 확인하지 못했습니다. 잠시 후 다시 시도해 주세요.';
            toggle.checked = false;
            clear.hidden = true;
        }
        box.hidden = false;
    }
    toggle.addEventListener('change', () => {
        if (!toggle.checked && !confirm('검색 기록 저장을 중지하고 기존 기록을 모두 삭제할까요?')) {
            toggle.checked = true;
            return;
        }
        refresh(toggle.checked ? 'ENABLE' : 'DISABLE');
    });
    clear.addEventListener('click', () => {
        if (confirm('검색 기록을 모두 삭제할까요?')) refresh('CLEAR');
    });
    // Count submitted searches, never keystrokes, private scopes or arbitrary URL parameters.
    form.addEventListener('submit', event => {
        const term = query.value.trim();
        if (!term || event.defaultPrevented) return;
        event.preventDefault();
        const submit = () => HTMLFormElement.prototype.submit.call(form);
        let sent = false;
        function finish() { if (!sent) { sent = true; submit(); } }
        setTimeout(finish,600);
        fetch(path,{method:'POST',keepalive:true,headers:{'Content-Type':'application/json'},
            body:JSON.stringify({action:'SEARCH',query:term})}).then(finish,finish);
    });
    refresh();
})();
