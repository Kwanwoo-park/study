(() => {
    const form = document.getElementById('search-form');
    const input = document.getElementById('search-query');
    const results = document.getElementById('search-results');
    const more = document.getElementById('member-search-more');
    const scope = form.elements.scope.value;
    const links = form.querySelectorAll('[data-scope]');
    let controller;
    let timer;
    let nextBeforeId;

    function scopeUrl(scope, query) {
        return '/search?' + new URLSearchParams({scope, query});
    }

    function showMembers(list, append) {
        if (!append) results.replaceChildren();
        results.classList.add('member-search-results');
        if (!append && !list.length) {
            results.textContent = '일치하는 회원이 없어요.';
            return;
        }
        list.forEach((member) => {
            const card = document.createElement('a');
            card.className = 'member-result-card';
            card.href = `/member/search/detail?id=${encodeURIComponent(member.id)}`;

            const img = document.createElement('img');
            img.src = member.profile;
            img.alt = '';
            img.className = 'member-result-profile';

            const memberName = document.createElement('span');
            memberName.className = 'member-result-name';
            memberName.textContent = member.name;
            card.append(img, memberName);
            results.append(card);
        });
    }

    async function search(query, beforeId = null) {
        if (!results || query.length > input.maxLength) return;
        if (!query) {
            results.textContent = '검색어를 입력해 주세요.';
            return;
        }
        controller?.abort();
        controller = new AbortController();
        const {signal} = controller;
        if (beforeId == null) results.textContent = '검색 중…';
        if (more) more.disabled = true;
        try {
            if (scope === 'MEMBER') {
                const params = new URLSearchParams({name: query});
                if (beforeId != null) params.set('beforeId', beforeId);
                const response = await fetch('/api/member/search?' + params,
                    {signal, credentials: 'include', cache: 'no-store'});
                if (!response.ok) throw new Error();
                const data = await response.json();
                if (data.result < 0 || !Array.isArray(data.list)) throw new Error();
                if (signal.aborted) return;
                showMembers(data.list, beforeId != null);
                nextBeforeId = data.nextBeforeId;
                more.hidden = nextBeforeId == null;
                more.textContent = '회원 더 보기';
            } else {
                const data = await SearchSections.load(query, scope, signal);
                if (!signal.aborted) SearchSections.render(results, data, query, scope === 'ALL');
            }
        } catch {
            if (signal.aborted) return;
            if (beforeId != null) more.textContent = '다음 결과 다시 불러오기';
            else results.textContent = '결과를 불러오지 못했어요. 다시 시도해 주세요.';
        } finally {
            if (more && !signal.aborted) more.disabled = false;
        }
    }

    more?.addEventListener('click', () => {
        if (!more.disabled && nextBeforeId != null) search(input.value.trim(), nextBeforeId);
    });
    input.addEventListener('input', () => {
        const query = input.value.trim();
        for (const link of links) link.href = scopeUrl(link.dataset.scope, query);
        if (scope !== 'MEMBER') return;
        nextBeforeId = null;
        more.hidden = true;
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
