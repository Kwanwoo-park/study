(() => {
    const {api,dialog,row,button,notify,el}=Study;
    async function reactions(type,key,author) {
        const path='/reactions/'+type+'/'+encodeURIComponent(key);
        const values=await api(path);
        const choices=row();
        const d=dialog('반응',choices);
        const draw=data=>{
            choices.replaceChildren(...['👍','❤️','😂','😮','😢','👏'].map(emoji=>
                button(emoji+' '+(data.counts[emoji]||0),async()=>{
                    const next=data.mine===emoji?'':emoji;
                    draw(await api(path+'?emoji='+encodeURIComponent(next),'PUT'));
                },data.mine===emoji?'primary':'')));
        };
        draw(values);
        if(author) d.append(button('이 작성자의 글 숨기기',async()=>{
            if(!confirm('팔로우는 유지하고 피드에서 글을 숨길까요?')) return;
            await api('/mute/'+author+'?mute=true','PUT');
            location.reload();
        }));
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
        link.href='/studio?room='+encodeURIComponent(room)+'#rooms';
        try {
            const data=await api('/rooms/'+encodeURIComponent(room));
            const summary=data.announcement||data.pins[0]?.text;
            link.replaceChildren('그룹 할 일 '+data.tasks.filter(t=>!t.done).length+' · 고정 '+data.pins.length);
            if(summary) link.append(el('span',{},' ｜ '+summary));
        } catch { /* Keep the navigation link available during reconnection. */ }
    }
    loadRoom();
})();
