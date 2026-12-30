export function createShelf(env, {render, title, link, label, empty, item}) {
    const {api, el, row, panel, button, caption, field, select, dialog} = env.Study;
    const {won, stamp} = env.StudyUI;

    async function saved() {
        const query = field('폴더 또는 메시지 검색', {type: 'search', maxlength: 120});
        const result = el('div');
        let page = 0;

        function messageCard(message) {
            const id = encodeURIComponent(message.id);
            const path = '/saved/' + id;
            const href = '/chat/chatRoom?roomId=' + encodeURIComponent(message.room) + '&messageId=' + id;
            const name = field('폴더', {value: message.folder, maxlength: 40});
            const move = button('이동', async () => {
                await api(path, 'PUT', {body: name.value});
                await load(page);
            });
            const remove = button('저장 해제', async () => {
                await api(path, 'DELETE');
                await load(page);
            });
            return panel(el('a', {href}, message.text), row(name, move, remove));
        }

        async function load(nextPage) {
            page = nextPage;
            const list = await api('/saved?' + new URLSearchParams({query: query.value, page}));
            const controls = row(
                page > 0 && button('이전', () => load(page - 1)),
                list.length === 30 && button('다음', () => load(page + 1))
            );
            result.replaceChildren(...list.map(messageCard), controls);
            if (!list.length) result.append(caption('표시할 저장 메시지가 없어요.'));
        }

        const search = button('검색', () => load(0));
        query.onkeydown = event => {
            if (event.key === 'Enter' && !event.isComposing) search.click();
        };
        await load(0);
        return [row(title('내 저장 메시지'), query, search), result];
    }

    async function posts() {
        const list = await api('/posts');
        const states = {DRAFT: '임시저장', SCHEDULED: '예약', TRASH: '휴지통'};
        function attachment(src, index) {
            const {mediaThumbnail, isVideoSource, videoPlayer, releaseVideo} = env.StudyUI;
            const thumb = el('img', {...mediaThumbnail(src), loading: 'lazy', class: 'post-thumb'});
            if (!isVideoSource(src)) return thumb;

            const label = (index + 1) + '번째 첨부 동영상';
            const play = el('button', {type: 'button', class: 'post-play', 'aria-label': label + ' 재생'}, thumb);
            play.onclick = () => {
                const player = videoPlayer(label, 'metadata');
                player.autoplay = true;
                const fallback = el('a', {href: src, download: '', hidden: true}, '재생할 수 없어요. 동영상 내려받기');
                player.addEventListener('error', () => {fallback.hidden = false;});
                const popup = dialog(label, player, fallback);
                const events = new AbortController();
                for (const event of ['hashchange', 'pagehide']) {
                    env.addEventListener(event, () => popup.close(), {signal: events.signal});
                }
                popup.addEventListener('close', () => {
                    events.abort();
                    releaseVideo(player);
                }, {once: true});
                player.src = src;
            };
            return play;
        }
        function card(p) {
            const path = '/posts/' + p.id;
            const trash = p.status === 'TRASH';
            const time = field('예약 시각 (한국 시간)', {type: 'datetime-local', value: p.at?.slice(0, 16)});
            const content = el('textarea', {class: 'note-body', maxlength: 8000, 'aria-label': '본문'}, p.content);
            const visibility = select('공개 범위', [['PUBLIC', '공개'], ['PRIVATE', '비공개']], p.visibility);
            async function save(publish, at) {
                if (at === '') throw Error('예약 시각을 선택해 주세요.');
                await api(path, 'PUT', {content: content.value, visibility: visibility.value, publish, at});
                render();
            }
            return panel(row(title(states[p.status]), p.at && caption((trash ? '자동 삭제 ' : '발행 ') + stamp(p.at))),
                p.price > 0 && caption('유료 · ' + won(p.price) + ' · ' + p.preview),
                row(p.photos.map(attachment)),
                !trash && env.StudyBlocks?.tools(content, 'post'), trash ? label(p.content) : content, trash ? button('원본 복구', async () => {await api(path + '/restore', 'POST'); render();}) :
                row(visibility, time, button('예약', () => save(false, time.value)), button('임시저장', () => save(false, null)),
                    button('지금 발행', () => save(true, null), 'primary')),
                button('영구 삭제', async () => {
                    if (env.confirm('첨부 파일과 글을 영구 삭제할까요?')) {await api(path, 'DELETE'); render();}
                }, 'danger'));
        }
        return [row(title('게시글 보관함'), link('새 글', '/board/write')), caption('삭제한 글은 30일 동안 복구할 수 있어요.'),
        ...(list.length ? list.map(card) : [empty('보관된 글이 없어요.')])];
    }

    async function muted() {
        const list = await api('/muted');
        return [panel(title('피드에서 숨긴 작성자'), caption('팔로우 상태는 그대로 유지해요.'),
            ...list.map(u => item(label(u.name), button('다시 보기', async () => {await api('/mute/' + u.id + '?mute=false', 'PUT'); render();}))))];
    }

    return {saved, posts, muted};
}
