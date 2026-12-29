(() => {
    const {api,dialog,row,button,notify,el}=Study;
    async function reactions(type, key, author, update) {
        const path = '/reactions/' + type + '/' + encodeURIComponent(key);
        const choices = row();
        choices.classList.add('reaction-options');
        const d = dialog('반응', choices);
        const draw = data => {
            update?.(data);
            choices.replaceChildren(...['❤️','👍','😂','😮','😢','👏'].map(emoji => {
                const selected = data.mine === emoji;
                const option = button(emoji + ' ' + (data.counts[emoji] || 0), async () => {
                    const next = selected ? '' : emoji;
                    d.guard = () => false;
                    choices.querySelectorAll('button').forEach(b => b.disabled = true);
                    try {
                        const saved = await api(path + '?emoji=' + encodeURIComponent(next), 'PUT');
                        if (type === 'board') {
                            update?.(saved);
                            d.close();
                        } else draw(saved);
                    } finally {
                        d.guard = null;
                        choices.querySelectorAll('button').forEach(b => b.disabled = false);
                    }
                }, selected ? 'primary' : '');
                option.setAttribute('aria-pressed', String(selected));
                return option;
            }));
        };
        choices.textContent = '불러오는 중…';
        try {
            const data = await api(path);
            if (!d.open) return;
            draw(data);
        } catch (error) {
            d.close();
            throw error;
        }
        if(author) d.append(button('이 작성자의 글 숨기기',async()=>{
            if(!confirm('팔로우는 유지하고 피드에서 글을 숨길까요?')) return;
            await api('/mute/'+author+'?mute=true','PUT');
            location.reload();
        }));
        if(type==='chat') {
            let revision = 0;
            const refresh = async id => {
                if (id !== key || !d.open || d.guard) return;
                const version = ++revision;
                try {
                    const current = await api(path);
                    if (d.open && !d.guard && version === revision) draw(current);
                } catch { /* Dialog can be reopened after a network error. */ }
            };
            window.refreshChatReactions = refresh;
            d.addEventListener('close', () => {
                if (window.refreshChatReactions === refresh) delete window.refreshChatReactions;
            }, {once: true});
            const folder=Study.field('저장할 폴더',{maxlength:40});
            d.append(row(folder,button('나만 저장',async()=>{
                await api('/saved/'+encodeURIComponent(key),'PUT',{body:folder.value});
                d.close();notify('작업실의 저장 메시지에 담았어요.');
            }),el('a',{href:'/studio#saved'},'저장 메시지')));
        }
        if(type==='chat') d.append(button('메시지 고정',async()=>{
            await api('/pins/'+encodeURIComponent(key)+'?pinned=true','PUT');
            d.close();notify('채팅방에 고정했어요.');loadRoom();
        }));
    }
    window.studyReactions=(...args)=>reactions(...args).catch(notify);
    async function loadRoom() {
        const room=document.querySelector('#room')?.value;
        const link=document.querySelector('#room-studio');
        if(!room||!link) return;
        try {
            const data=await api('/rooms/'+encodeURIComponent(room));
            const summary=data.announcement||data.pins[0]?.text;
            link.replaceChildren('그룹 할 일 '+data.tasks.filter(t=>!t.done).length+' · 고정 '+data.pins.length);
            if(summary) link.append(el('span',{},' ｜ '+summary));
        } catch { /* Keep the navigation link available during reconnection. */ }
    }
    loadRoom();
})();
