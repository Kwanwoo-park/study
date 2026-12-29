(() => {
    const labels = {BOARD:'게시글', COMMENT:'댓글', TALK:'텍스트 채팅', IMAGE:'이미지 채팅',
        TODO:'할 일 완료', DIARY:'일기', MEMO:'메모', LIKE:'반응', SAVE:'북마크', SHARE:'공유', VIEW:'게시글 조회'};
    function calendar({month,days}) {
        const [year,m] = month.split('-').map(Number);
        const grid = document.createElement('div');
        grid.className = 'feed-days';
        const add = label => {
            const cell = document.createElement('span');
            cell.textContent = label;
            grid.append(cell);
            return cell;
        };
        for (const weekday of '일월화수목금토') add(weekday);
        const start = new Date(year,m-1,1).getDay();
        for (let day=1; day<=new Date(year,m,0).getDate(); day++) {
            const cell = add(day);
            if (day === 1) cell.style.gridColumnStart = start+1;
            if (days.includes(day)) {
                cell.className = 'active';
                cell.setAttribute('aria-label',day+'일 활동함');
            }
        }
        const block = document.createElement('div');
        block.append(m+'월 · 수집된 활동 '+days.length+'일',grid);
        return block;
    }
    function render(data, personal, range) {
        if (range === 'DAYS') return calendar(data);
        const fragment = document.createDocumentFragment();
        if (range === 'PEOPLE') {
            for (const person of data) {
                const link = document.createElement('a');
                link.href = '/member/search/detail?id=' + encodeURIComponent(person.id);
                const name = document.createElement('strong');
                name.textContent = person.name;
                link.append(name,'공통 팔로우 '+person.mutual+'명');
                fragment.append(link);
            }
            if (!data.length) fragment.append('공통으로 팔로우하는 회원이 없습니다.');
        } else if (personal) {
            for (const [key, label] of Object.entries(labels)) {
                const line = document.createElement('p');
                const count = document.createElement('strong');
                count.textContent = (data[key] || 0).toLocaleString('ko-KR') + '건';
                line.append(label, count);
                fragment.append(line);
            }
        } else {
            for (const post of data) {
                const link = document.createElement('a');
                link.href = '/board/view?id=' + encodeURIComponent(post.boardId);
                const author = document.createElement('strong');
                author.textContent = post.author;
                const text = document.createElement('span');
                text.textContent = post.text || '사진 게시글';
                link.append(author, text);
                fragment.append(link);
            }
            if (!data.length) fragment.append('아직 표시할 게시글이 없습니다.');
        }
        return fragment;
    }

    for (const id of ['feed-activity','feed-discover']) {
        const panel = document.getElementById(id);
        const personal = id === 'feed-activity';
        const output = panel.querySelector('.feed-discovery');
        const buttons = panel.querySelectorAll('[data-range]');
        let request;
        async function load() {
            request?.abort();
            if (!panel.open) {
                request = null;
                return;
            }
            request = new AbortController();
            const {signal} = request;
            const range = panel.querySelector('[aria-pressed="true"]').dataset.range;
            const path = range === 'DAYS' ? 'days' : range === 'PEOPLE' ? 'people' :
                personal ? 'me?week=' + (range === 'WEEK') : 'posts?range=' + range;
            output.textContent = '불러오는 중…';
            try {
                const response = await fetch('/api/activity/' + path, {cache:'no-store', signal});
                if (!response.ok) throw Error();
                const data = await response.json();
                if (!signal.aborted) output.replaceChildren(render(data, personal, range));
            } catch {
                if (!signal.aborted) output.textContent = '정보를 불러오지 못했습니다. 다시 시도해 주세요.';
            }
        }
        panel.addEventListener('toggle', () => {
            // Selecting a range can start its request before the queued toggle event arrives.
            if (!panel.open || !request) load();
        });
        for (const button of buttons) button.addEventListener('click', () => {
            for (const item of buttons) item.setAttribute('aria-pressed', String(item === button));
            load();
        });
    }
})();
