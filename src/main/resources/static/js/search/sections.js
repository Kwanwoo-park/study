const SearchSections = (() => {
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

    function createSection(section, query, showMore) {
        const block = document.createElement('section');
        block.className = query ? 'search-group' : 'col-12 col-md-6';
        const title = document.createElement('h2');
        title.className = 'h6';
        title.textContent = section.title;
        const list = document.createElement('div');
        list.className = 'list-group';
        list.append(...section.items.map(createLink));
        if (showMore) {
            const scope = section.title === '저장한 글' ? 'SAVED' : section.items[0]?.type;
            if (['BOARD', 'SAVED', 'MEMBER'].includes(scope)) {
                const more = document.createElement('a');
                more.href = '/search?' + new URLSearchParams({scope, query});
                more.textContent = '더 보기';
                title.append(more);
            }
        }
        block.append(title, list);
        return block;
    }


    async function load(query, scope, signal) {
        const params = new URLSearchParams({query});
        const personal = '/api/member/hub';
        const discover = '/api/studio/discover';
        const paths = scope === 'ALL' ? [personal, discover]
            : [['SAVED', 'TODO', 'MEMO'].includes(scope) ? personal : discover];
        if (scope !== 'ALL') params.set('scope', scope);
        const replies = await Promise.allSettled(paths.map(async path => {
            const response = await fetch(path + '?' + params, {signal, cache: 'no-store'});
            if (!response.ok) throw new Error('검색 실패');
            const sections = await response.json();
            if (!Array.isArray(sections)) throw new Error('잘못된 응답');
            return sections;
        }));
        return {
            sections: replies.flatMap(part => part.status === 'fulfilled' ? part.value : []),
            partial: replies.some(part => part.status === 'rejected')
        };
    }

    function render(results, {sections, partial}, query = '', showMore = false) {
        const content = sections.map(section => createSection(section, query, showMore));
        if (partial) content.unshift('일부 항목을 불러오지 못했습니다. 다시 시도해 주세요.');
        else if (!content.length) content.push(query ? '일치하는 기록이 없어요.' : '지금 이어서 할 작업이 없어요.');
        results.replaceChildren(...content);
    }

    return {load, render};
})();
