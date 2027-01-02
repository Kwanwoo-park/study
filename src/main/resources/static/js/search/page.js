(() => {
    const form = document.getElementById('search-form');
    const input = document.getElementById('search-query');
    const results = document.getElementById('search-results');
    const more = document.getElementById('member-search-more');
    const scope = form.elements.scope.value;
    const links = document.querySelectorAll('.search-scopes [data-scope]');
    const request = StudyClient.latestRead();
    const pending = StudyUI.debounce(query => {
        history.replaceState(null, '', scopeUrl(scope, query));
        search(query);
    });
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
        const signal = request.start();
        if (beforeId == null) results.textContent = '검색 중…';
        if (more) more.disabled = true;
        try {
            if (scope === 'MEMBER') {
                const params = new URLSearchParams({name: query});
                if (beforeId != null) params.set('beforeId', beforeId);
                const data = await StudyClient.getJson('/api/member/search?' + params, {signal, cache: 'no-store'});
                if (!Array.isArray(data.list)) throw new Error();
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
    input.addEventListener('input', event => {
        const query = input.value.trim();
        for (const link of links) link.href = scopeUrl(link.dataset.scope, query);
        if (scope !== 'MEMBER') return;
        nextBeforeId = null;
        more.hidden = true;
        request.cancel();
        if (event.isComposing) pending.cancel();
        else pending.schedule(query);
    });
    form.addEventListener('submit', () => {
        pending.cancel();
        request.cancel();
    });
    search(input.value.trim());
})();
