export function bindPolls(window, api) {
    const {document, StudyUI} = window;
    const overlay = document.getElementById('chat-details-overlay');
    const list = document.getElementById('chat-polls-list');
    const status = document.getElementById('chat-polls-status');
    const form = document.getElementById('chat-poll-form');
    const request = window.StudyClient.latestRead();
    let saving = false;

    function render(poll) {
        const {el} = StudyUI;
        const ends = new Date(poll.endsAt).toLocaleString('ko-KR');
        const card = el('article', {class: 'chat-poll-card'}, el('strong', {}, poll.title),
            el('p', {class: 'chat-details-muted'}, `${poll.closed ? '투표 종료' : '진행 중'} · ${ends}`));
        for (const [index, label] of poll.options.entries()) {
            const button = el('button', {class: 'btn btn-outline-primary btn-sm', type: 'button'},
                `${label} · ${poll.counts[index]}표${poll.myChoice === index ? ' (내 선택)' : ''}`);
            button.disabled = poll.closed;
            button.setAttribute('aria-pressed', String(poll.myChoice === index));
            button.addEventListener('click', () => mutate(`/${poll.id}/vote`, 'PUT', {optionIndex: index}, button));
            card.append(button);
        }
        return card;
    }

    async function load() {
        const signal = request.start();
        try {
            const polls = await api.polls('', {signal});
            if (signal.aborted || overlay.hidden) return;
            list.replaceChildren(...polls.map(render));
            status.textContent = polls.length ? '최근 투표 최대 20개를 표시합니다.' : '아직 투표가 없어요.';
        } catch (error) {
            if (signal.aborted) return;
            list.replaceChildren();
            status.textContent = error.message;
        } finally {
            request.finish(signal);
        }
    }

    async function mutate(path, method, payload, button) {
        if (saving) return;
        saving = true;
        button.disabled = true;
        try {
            await api.polls(path, {method, jsonBody: payload});
            if (method === 'POST') {
                form.reset();
                document.getElementById('chat-polls-create').open = false;
            }
            await load();
        } catch (error) {
            status.textContent = error.message;
        } finally {
            saving = false;
            button.disabled = false;
        }
    }

    form.addEventListener('submit', event => {
        event.preventDefault();
        const title = document.getElementById('chat-poll-title').value.trim();
        const options = document.getElementById('chat-poll-options').value.split('\n').map(line => line.trim()).filter(Boolean);
        const durationHours = Number(document.getElementById('chat-poll-duration').value);
        mutate('', 'POST', {title, options, durationHours}, form.querySelector('button[type="submit"]'));
    });
    document.getElementById('chat-details-open').addEventListener('click', load);
    document.getElementById('chat-polls-refresh').addEventListener('click', load);
    window.addEventListener('chat:polls-updated', () => { if (!overlay.hidden && !saving) load(); });
}
