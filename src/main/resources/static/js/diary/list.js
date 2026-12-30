document.addEventListener('DOMContentLoaded', function() {
    const diaryList = document.getElementById('diaryList');
    const sentinel = document.getElementById('diaryScrollSentinel');
    const status = document.getElementById('diaryLoadStatus');
    const emptyMessage = document.getElementById('diaryEmptyMessage');
    const searchForm = document.getElementById('diarySearchForm');
    const searchInput = document.getElementById('diarySearchInput');
    const searchClearButton = document.getElementById('diarySearchClearButton');
    const diaryCount = document.getElementById('diaryCount');

    let nextPage = Number(diaryList.dataset.nextPage);
    let hasNext = diaryList.dataset.hasNext === 'true';
    let searchTitle = '';
    const request = StudyClient.latestRead();

    function formatDate(value) {
        if (!value) return '';
        const date = new Date(value);
        if (Number.isNaN(date.getTime())) return value;

        const pad = number => String(number).padStart(2, '0');
        return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} `
                + `${pad(date.getHours())}:${pad(date.getMinutes())}`;
    }

    function appendDiary(diary) {
        const {el} = StudyUI;
        const title = el('div', {class: 'diary-title-group'}, el('strong', {}, diary.title));
        const row = el('div', {class: 'd-flex justify-content-between align-items-center'},
            title, el('small', {}, formatDate(diary.registerTime)));
        diaryList.append(el('a', {
            class: 'list-group-item list-group-item-action',
            href: '/diary/write?id=' + encodeURIComponent(diary.id)
        }, row));
    }

    function showRetry(message) {
        status.textContent = message;
        const retryButton = document.createElement('button');
        retryButton.type = 'button';
        retryButton.className = 'btn btn-outline-secondary btn-sm diary-retry-button';
        retryButton.textContent = '다시 시도';
        retryButton.addEventListener('click', loadNextPage, { once: true });
        status.append(retryButton);
    }

    async function loadNextPage() {
        if (request.active || !hasNext) return;

        let loadSucceeded = false;
        const signal = request.start();
        observer.unobserve(sentinel);
        status.textContent = '이전 일기를 불러오는 중입니다...';

        try {
            const endpoint = searchTitle
                    ? `/api/diary/search?title=${encodeURIComponent(searchTitle)}&page=${nextPage}`
                    : `/api/diary/list?page=${nextPage}`;
            const body = await StudyClient.json(endpoint, {credentials: 'include', signal},
                {fallback: '일기를 불러오지 못했습니다'});
            if (signal.aborted) return;

            body.diaries.forEach(appendDiary);
            hasNext = body.hasNext === true;
            nextPage = body.nextPage;
            diaryCount.textContent = body.totalCount;
            const hasDiary = diaryList.querySelector('.list-group-item') !== null;
            emptyMessage.textContent = searchTitle
                    ? '검색 결과가 없습니다.'
                    : '작성한 일기가 없습니다.';
            emptyMessage.classList.toggle('is-hidden', hasDiary);
            status.textContent = !hasDiary || hasNext ? '' : '모든 일기를 불러왔습니다.';
            loadSucceeded = true;
        } catch (error) {
            if (!signal.aborted) showRetry(error.message);
        } finally {
            request.finish(signal);
            if (!signal.aborted && hasNext && loadSucceeded) observer.observe(sentinel);
        }
    }

    function startQuery(title) {
        request.cancel();
        observer.unobserve(sentinel);
        searchTitle = title;
        nextPage = 0;
        hasNext = true;
        diaryList.replaceChildren();
        emptyMessage.classList.add('is-hidden');
        status.textContent = '';
        loadNextPage();
    }

    const observer = new IntersectionObserver(function(entries) {
        if (entries.some(entry => entry.isIntersecting)) {
            loadNextPage();
        }
    }, {
        rootMargin: '0px 0px 240px 0px'
    });

    if (hasNext) {
        observer.observe(sentinel);
    }

    StudyUI.bindListSearch({
        form: searchForm, input: searchInput, clear: searchClearButton, search: startQuery,
        showClear(visible) { searchClearButton.classList.toggle('is-hidden', !visible); }
    });
});
