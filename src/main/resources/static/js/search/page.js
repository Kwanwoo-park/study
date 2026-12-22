(() => {
    const form = document.getElementById('search-form');
    const input = document.getElementById('search-query');
    const results = document.getElementById('search-results');
    const scope = form.elements.scope.value;
    const links = form.querySelectorAll('[data-scope]');
    let controller;
    let timer;

    function scopeUrl(scope, query) {
        return '/search?' + new URLSearchParams({scope, query});
    }

    function showMembers(list) {
        results.replaceChildren();
        results.classList.add('member-search-results');
        if (!list.length) {
            results.textContent = '일치하는 회원이 없어요.';
            return;
        }
        list.forEach((member) => {
            const card = document.createElement('a');
            card.className = 'member-result-card';
            card.href = `/member/search/detail?email=${encodeURIComponent(member.email)}`;

            const img = document.createElement('img');
            img.src = member.profile;
            img.alt = '';
            img.className = 'member-result-profile';

            const info = document.createElement('div');
            info.className = 'member-result-info';

            const memberName = document.createElement('span');
            memberName.className = 'member-result-name';
            memberName.innerText = member.name;

            const email = document.createElement('span');
            email.className = 'member-result-email';
            email.innerText = member.email;

            info.append(memberName);
            info.append(email);
            card.append(img);
            card.append(info);
            results.append(card);
        });
    }

    async function search(query) {
        if (!results || query.length > input.maxLength) return;
        if (!query) {
            results.textContent = '검색어를 입력해 주세요.';
            return;
        }
        controller?.abort();
        controller = new AbortController();
        const {signal} = controller;
        results.textContent = '검색 중…';
        try {
            if (scope === 'MEMBER') {
                const response = await fetch('/api/member/search?' + new URLSearchParams({name: query}),
                    {signal, credentials: 'include', cache: 'no-store'});
                if (!response.ok) throw new Error();
                const data = await response.json();
                if (data.result < 0 || !Array.isArray(data.list)) throw new Error();
                if (!signal.aborted) showMembers(data.list);
            } else {
                const data = await SearchSections.load(query, scope, signal);
                if (!signal.aborted) SearchSections.render(results, data, query, scope === 'ALL');
            }
        } catch {
            if (!signal.aborted) results.textContent = '결과를 불러오지 못했어요. 다시 시도해 주세요.';
        }
    }

    input.addEventListener('input', () => {
        const query = input.value.trim();
        for (const link of links) link.href = scopeUrl(link.dataset.scope, query);
        if (scope !== 'MEMBER') return;
        clearTimeout(timer);
        controller?.abort();
        timer = setTimeout(() => {
            history.replaceState(null, '', scopeUrl(scope, query));
            search(query);
        }, 250);
    });
    form.addEventListener('submit', () => {
        clearTimeout(timer);
        controller?.abort();
    });
    search(input.value.trim());
})();
