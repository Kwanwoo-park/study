(() => {
    const {api, el, button, caption, row} = Study;
    const drawer = document.getElementById('shared-resources');
    const content = document.getElementById('resource-content');
    const room = encodeURIComponent(document.getElementById('room').value);
    let revision = 0;

    async function open() {
        const ticket = ++revision;
        content.replaceChildren();
        if (!drawer.open) return;
        const files = el('div'), links = el('div');
        let page = 0;
        const more = button('더 보기', load);
        async function load() {
            const results = await api('/rooms/' + room + '/resources?page=' + page);
            if (ticket !== revision) return;
            for (const message of results) {
                for (const hit of message.text.matchAll(/https?:\/\/[^\s<>"']+/gi)) {
                    let url;
                    try { url = new URL(hit[0]); } catch { continue; }
                    if (url.username || url.password) continue;
                    const isFile = /\.(pdf|zip|txt|csv|docx?|xlsx?|pptx?|hwp[x]?|gz|7z|mp[34]|jpe?g|png|webp)$/i.test(url.pathname);
                    const link = el('a', {href:url.href, target:'_blank', rel:'noopener noreferrer', class:'text-break'}, url.host + url.pathname);
                    const source = el('a', {href:'/chat/chatRoom?roomId='+room+'&messageId='+encodeURIComponent(message.id)}, '원문');
                    (isFile ? files : links).append(row(link, source));
                }
            }
            page++;
            more.hidden = results.length < 30;
            content.replaceChildren(caption('파일 링크 · '+files.childElementCount), files, caption('웹 링크 · '+links.childElementCount), links, more);
        }
        content.append(caption('자료를 찾는 중…'));
        try { await load(); } catch (error) { if (ticket === revision) content.replaceChildren(caption(error.message), more); }
    }
    drawer.addEventListener('toggle', open);
    document.getElementById('chat-details-open').addEventListener('click', () => {drawer.open = false; content.replaceChildren();});
    window.addEventListener('chat:room-details-change', () => { if (drawer.open) open(); });
})();
