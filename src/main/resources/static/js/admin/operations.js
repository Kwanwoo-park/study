(() => {
    const {api, el, row, panel, button, caption, field} = Study;
    const title = name => el('h2', {}, name);
    const at = stamp => stamp ? stamp.slice(0, 19).replace('T', ' ') : '—';
    const badge = (value, tone) => el('span', {class:'ops-badge is-' + tone}, value);
    const labels = {club:'옥상 클럽 전체', cinema:'상영회', videos:'영상 기록·참여', groups:'그룹 할 일·고정', sharing:'메모 폴더·공유'};
    const incidents = '/admin/system/incidents';

    function signal(label, count, href, unit='건') {
        return el(href ? 'a' : 'div', {href, class: count ? 'ops-attention' : ''},
            el('span', {}, label), el('strong', {}, count == null ? '—' : count.toLocaleString('ko-KR') + unit));
    }

    function health(data) {
        const {checkedAt, alerts} = data.sample;
        const stale = checkedAt && Date.parse(data.at + '+09:00') - Date.parse(checkedAt + '+09:00') > 60000;
        const status = !checkedAt ? badge('첫 점검 대기', 'warn') : stale ? badge('점검 지연', 'warn')
            : alerts.length ? badge('경보 발생', 'bad') : badge('경보 없음', 'good');
        const notice = alerts.map(message => {
            const href = message.startsWith('Redis') ? '/admin/redis'
                : message.startsWith('Kafka') ? '/admin/kafka' : incidents + '?status=5xx';
            return el('a', {class:'ops-alert', href}, message, el('span', {}, '확인하기 →'));
        });
        return panel(row(title('운영 현황'), status, el('span', {class:'studio-spacer'}), button('새로고침', render)),
            caption('조회 ' + at(data.at) + ' · 한국 시간' + (checkedAt ? ' · 마지막 경보 점검 ' + at(checkedAt) : '')),
            el('div', {class:'ops-metrics'},
                signal('미확인 장애', data.unacknowledged, incidents),
                signal('최근 1분 5xx', data.recentFailures, incidents + '?status=5xx'),
                signal('직전 실행 실패', data.failedJobs, '#jobs', '개'),
                signal('중지한 기능', Object.values(data.flags).filter(value => !value).length, null, '개')),
            stale && el('p', {class:'ops-empty'}, '점검 결과가 1분 넘게 갱신되지 않았습니다. 예약 작업에서 OpsMonitor.check를 확인하세요.'),
            notice,
            row(el('a', {href:'#review'}, '대기·오류 확인'), el('a', {href:'#audits'}, '관리 이력'),
                el('a', {href:'/admin/redis'}, 'Redis 운영'), el('a', {href:'/admin/kafka'}, 'Kafka 운영')));
    }

    function features(flags, update) {
        const list = el('div', {class:'ops-features'});
        function draw() {
            list.replaceChildren(...Object.entries(labels).filter(([name]) => Object.hasOwn(flags, name)).map(([name, text]) => {
                const enabled = flags[name];
                const blocked = name === 'cinema' && flags.club === false;
                const action = enabled ? '중지' : '재개';
                const control = button(action, async () => {
                    const note = name === 'club' && enabled ? ' 상영회도 함께 중지됩니다.' : '';
                    if (!confirm(text + ' 기능을 ' + action + '할까요?' + note)) return;
                    await api('/admin/flags/' + name + '?enabled=' + !enabled, 'PUT');
                    flags[name] = !enabled;
                    draw();
                    update();
                });
                control.disabled = blocked;
                control.setAttribute('aria-label', text + ' ' + action);
                return row(el('span', {class:'studio-grow'}, text),
                    blocked ? badge('클럽 중지 중', 'warn') : enabled ? badge('사용 중', 'good') : badge('중지됨', 'warn'), control);
            }));
        }
        draw();
        return panel(title('기능 관리'), list);
    }

    function maintenance(plan) {
        const start = field('점검 시작', {type:'datetime-local', value:plan.start?.slice(0,16)});
        const end = field('점검 종료', {type:'datetime-local', value:plan.end?.slice(0,16)});
        const message = field('회원에게 표시할 점검 안내', {value:plan.message, maxlength:200});
        const feedback = el('div', {class:'studio-caption', role:'status'});
        const cancel = plan.active ? '점검 종료' : '예약 취소';
        const save = button(plan.end ? '일정 변경' : '점검 예약', async () => {
            const value = {message:message.value.trim(), start:start.value, end:end.value};
            const begins = Date.parse(value.start + '+09:00');
            const ends = Date.parse(value.end + '+09:00');
            if (!value.message || !(begins < ends) || ends <= Date.now()) {
                feedback.textContent = '안내 문구와 시작·종료 시각을 확인하세요. 종료 시각은 현재보다 늦어야 합니다.';
                return;
            }
            const notice = begins <= Date.now() ? '지금부터 쓰기가 중지됩니다.' : '예약 시각부터 쓰기가 중지됩니다.';
            if (confirm(at(value.start) + ' ~ ' + at(value.end) + ' (한국 시간)\n' + value.message + '\n' + notice + ' 저장할까요?')) {
                await change('PUT', value);
            }
        }, 'primary');
        const stop = button(cancel, async () => {
            if (confirm(plan.active ? '점검을 종료하고 회원의 쓰기를 재개할까요?' : '예약된 점검을 취소할까요?')) {
                await change('DELETE');
            }
        }, 'danger');
        async function change(method, value) {
            save.disabled = stop.disabled = true;
            try {
                await api('/admin/maintenance', method, value);
                if (save.isConnected) await render();
            } finally {
                save.disabled = stop.disabled = false;
            }
        }
        const label = (text, input) => el('label', {}, text, input);
        return panel(row(title('서비스 점검'), plan.active ? badge('점검 중', 'warn') : plan.end ? badge('예약됨', 'warn') : caption('예약 없음')),
            caption('한국 시간 기준으로 일반 회원의 변경 요청과 채팅 전송을 일시 중지합니다.'),
            el('div', {class:'ops-schedule'}, label('점검 안내', message), label('시작', start), label('종료', end)),
            feedback, row(save, plan.end && stop));
    }

    function overview(data) {
        const summary = el('div', {}, health(data));
        return [summary, el('div', {class:'ops-controls'},
            features(data.flags, () => summary.replaceChildren(health(data))), maintenance(data.maintenance))];
    }

    const root = document.getElementById('admin-operations');
    const links = document.querySelectorAll('.admin-ops-links a');
    const pages = {
        overview: async () => overview(await api('/admin/ops/overview')),
        review: () => window.adminWorkReview(),
        audits: () => window.adminAuditHistory(),
        performance: () => window.adminStatistics.performance(render),
        usage: () => window.adminStatistics.usage(render),
        resources: () => [window.adminDiagnostics.resources()],
        jobs: () => [window.adminDiagnostics.jobs()],
        traces: () => [window.adminDiagnostics.traces()]
    };
    let revision = 0;
    async function render() {
        const requested = location.hash.slice(1) || (new URLSearchParams(location.search).has('trace') ? 'traces' : '');
        const tab = Object.hasOwn(pages, requested) ? requested : 'overview';
        const ticket = ++revision;
        for (const link of links) {
            if (link.hash === '#' + tab) link.setAttribute('aria-current', 'page');
            else link.removeAttribute('aria-current');
        }
        root.textContent = '불러오는 중…';
        try {
            const nodes = await pages[tab]();
            if (ticket === revision) root.replaceChildren(...nodes);
        } catch (error) {
            if (ticket === revision) root.replaceChildren(panel(error.message, button('다시 시도', render)));
        }
    }
    window.addEventListener('hashchange', render);
    render();
})();
