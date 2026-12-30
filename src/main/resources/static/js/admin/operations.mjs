import {createRouter} from '../core/router.mjs';
import {createAuditHistory} from './audit-history.mjs';
import {createDiagnostics} from './diagnostics.mjs';
import {createStatistics} from './ops-statistics.mjs?v=20261230-usage-trends';
import {createWorkReview} from './work-review.mjs';
import {opsComponents, at, incidents} from './ops-components.mjs';

export function mountOperations(target) {
    const {Study, document, location} = target;
    const {api, el, row, panel, button, caption, field} = Study;
    const {title, badge} = opsComponents(Study);
    const labels = {club:'옥상 클럽 전체', cinema:'상영회', videos:'영상 기록·참여', groups:'그룹 할 일·고정', sharing:'메모 폴더·공유'};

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
        const checked = checkedAt && checkedAt.slice(0,10) === data.at?.slice(0,10) ? checkedAt.slice(11,19) : at(checkedAt);
        return panel(row(title('운영 현황'), status, button('새로고침', render)),
            el('div', {class:'ops-checked studio-caption'},
                el('span', {}, '조회 ' + at(data.at) + ' (한국 시간)'),
                checkedAt && el('span', {}, '마지막 경보 점검 ' + checked)),
            el('div', {class:'ops-metrics'},
                signal('미확인 장애', data.unacknowledged, incidents + '?status=pending'),
                signal('최근 1분 5xx', data.recentFailures, incidents + '?status=5xx'),
                signal('직전 실행 실패', data.failedJobs, '#jobs/failed', '개'),
                signal('중지한 기능', Object.values(data.flags).filter(value => !value).length, null, '개')),
            stale && el('p', {class:'ops-empty'}, '점검 결과가 1분 넘게 갱신되지 않았습니다. 예약 작업에서 OpsMonitor.check를 확인하세요.'),
            notice,
            el('nav', {class:'ops-shortcuts', 'aria-label':'운영 바로가기'},
                el('a', {href:'#review'}, '대기·오류'), el('a', {href:'#audits'}, '관리 이력'),
                el('a', {href:'/admin/redis'}, 'Redis 운영'), el('a', {href:'/admin/kafka'}, 'Kafka 운영')));
    }

    function features(flags, update) {
        const list = el('div', {class:'ops-features'});
        const feedback = el('div', {class:'ops-feedback', role:'status'});
        let updating = false;
        function draw() {
            list.replaceChildren(...Object.entries(labels).filter(([name]) => Object.hasOwn(flags, name)).map(([name, text]) => {
                const enabled = flags[name];
                const blocked = name === 'cinema' && flags.club === false;
                const action = enabled ? '중지' : '재개';
                const control = button(action, async () => {
                    if (updating || blocked) return;
                    const note = name === 'club' && enabled ? ' 상영회도 함께 중지됩니다.' : '';
                    if (!target.confirm(text + ' 기능을 ' + action + '할까요?' + note)) return;
                    updating = true;
                    feedback.dataset.state = 'pending';
                    feedback.textContent = text + ' 설정을 변경하고 있습니다…';
                    try {
                        await api('/admin/flags/' + name + '?enabled=' + !enabled, 'PUT');
                        flags[name] = !enabled;
                        feedback.dataset.state = 'success';
                        feedback.textContent = text + ' 기능을 ' + action + '했습니다.';
                        draw();
                        update();
                        list.querySelector?.('[data-feature="' + name + '"]')?.focus({preventScroll:true});
                    } catch (error) {
                        feedback.dataset.state = 'error';
                        feedback.textContent = text + ' 설정 변경 실패 · ' + error.message;
                    } finally {
                        updating = false;
                    }
                });
                control.disabled = blocked;
                control.setAttribute('data-feature', name);
                control.setAttribute('aria-label', text + ' ' + action);
                return row(el('span', {class:'studio-grow'}, text),
                    blocked ? badge('클럽 중지 중', 'warn') : enabled ? badge('사용 중', 'good') : badge('중지됨', 'warn'), control);
            }));
        }
        draw();
        return panel(title('기능 관리'), list, feedback);
    }

    // Keep an unfinished schedule only while this admin page is open.
    let draft = null;
    let scheduleNotice = '';
    function maintenance(plan) {
        const original = {message:plan.message || '', start:plan.start?.slice(0,16) || '', end:plan.end?.slice(0,16) || ''};
        const selected = draft?.values || original;
        const start = field('점검 시작', {type:'datetime-local', value:selected.start});
        const end = field('점검 종료', {type:'datetime-local', value:selected.end});
        const message = field('회원에게 표시할 점검 안내', {value:selected.message, maxlength:200, autocomplete:'off'});
        const inputs = {message, start, end};
        const feedback = el('div', {id:'ops-plan-feedback', class:'ops-feedback', role:'status'});
        const reset = button('수정 취소', () => {
            for (const [key, input] of Object.entries(inputs)) input.value = original[key];
            edited();
            message.focus();
        });
        const changed = values => Object.keys(original).some(key => values[key] !== original[key]);
        function edited() {
            const values = {message:message.value, start:start.value, end:end.value};
            draft = changed(values) ? {base:draft?.base || original, values} : null;
            showDraft();
        }
        function showDraft() {
            reset.hidden = !draft;
            for (const input of Object.values(inputs)) {
                input.removeAttribute('aria-invalid');
                input.removeAttribute('aria-describedby');
            }
            feedback.dataset.state = 'draft';
            feedback.textContent = !draft ? '' : changed(draft.base)
                ? '서버의 점검 일정이 바뀌었습니다. 수정 취소를 누르면 최신 일정이 표시됩니다.'
                : '저장하지 않은 변경 사항이 있습니다.';
        }
        for (const input of Object.values(inputs)) input.oninput = edited;
        if (draft && !changed(draft.values)) draft = null;
        showDraft();
        function invalid(input, reason) {
            feedback.dataset.state = 'error';
            feedback.textContent = reason;
            input.setAttribute('aria-invalid', 'true');
            input.setAttribute('aria-describedby', 'ops-plan-feedback');
            input.focus();
        }
        const cancel = plan.active ? '점검 종료' : '예약 취소';
        const save = button(plan.end ? '일정 변경' : '점검 예약', async () => {
            const value = {message:message.value.trim(), start:start.value, end:end.value};
            const begins = Date.parse(value.start + '+09:00');
            const ends = Date.parse(value.end + '+09:00');
            if (!value.message) return invalid(message, '회원에게 표시할 점검 안내를 입력하세요.');
            if (!Number.isFinite(begins)) return invalid(start, '점검 시작 시각을 선택하세요.');
            if (!Number.isFinite(ends)) return invalid(end, '점검 종료 시각을 선택하세요.');
            if (ends <= begins) return invalid(end, '종료 시각은 시작 시각보다 늦어야 합니다.');
            if (ends <= Date.now()) return invalid(end, '종료 시각은 현재 시각보다 늦어야 합니다.');
            if (draft && changed(draft.base) && !target.confirm('편집 중 서버의 점검 일정이 바뀌었습니다. 최신 일정을 덮어쓸까요?')) return;
            const notice = begins <= Date.now() ? '지금부터 쓰기가 중지됩니다.' : '예약 시각부터 쓰기가 중지됩니다.';
            if (target.confirm(at(value.start) + ' ~ ' + at(value.end) + ' (한국 시간)\n' + value.message + '\n' + notice + ' 저장할까요?')) {
                await change('PUT', value);
            }
        }, 'primary');
        const stop = button(cancel, async () => {
            const note = draft ? '저장하지 않은 수정 사항도 삭제됩니다. ' : '';
            if (target.confirm(note + (plan.active ? '점검을 종료하고 회원의 쓰기를 재개할까요?' : '예약된 점검을 취소할까요?'))) {
                await change('DELETE');
            }
        }, 'danger');
        async function change(method, value) {
            const submitted = draft;
            const controls = [save, stop, reset, ...Object.values(inputs)];
            controls.forEach(control => control.disabled = true);
            try {
                await api('/admin/maintenance', method, value);
                if (draft !== submitted) return;
                draft = null;
                scheduleNotice = method === 'DELETE' ? (plan.active ? '점검을 종료했습니다.' : '예약을 취소했습니다.') : '점검 일정을 저장했습니다.';
                if (save.isConnected) await render();
            } catch (error) {
                feedback.dataset.state = 'error';
                feedback.textContent = '점검 일정 변경 실패 · ' + error.message;
            } finally {
                controls.forEach(control => control.disabled = false);
            }
        }
        const label = (text, input) => el('label', {}, text, input);
        return panel(row(title('점검 일정'), plan.active ? badge('점검 중', 'warn') : plan.end ? badge('예약됨', 'warn') : caption('예약 없음')),
            caption('한국 시간 기준으로 일반 회원의 변경 요청과 채팅 전송을 일시 중지합니다.'),
            el('div', {class:'ops-schedule'}, label('점검 안내', message), label('시작', start), label('종료', end)),
            feedback, row(save, reset, plan.end && stop));
    }

    function overview(data) {
        const summary = el('div', {}, health(data));
        const notice = scheduleNotice;
        scheduleNotice = '';
        return [el('div', {class:'ops-feedback', role:'status', 'data-state':'success'}, notice), summary, el('div', {class:'ops-controls'},
            features(data.flags, () => summary.replaceChildren(health(data))), maintenance(data.maintenance))];
    }

    const root = document.getElementById('admin-operations');
    const links = document.querySelectorAll('.admin-ops-links a');
    const diagnostics = createDiagnostics(target);
    const pages = {
        overview: () => api('/admin/ops/overview'),
        review: createWorkReview(target),
        audits: createAuditHistory(target),
        ...createStatistics(target),
        resources: () => [diagnostics.resources()],
        jobs: filter => [diagnostics.jobs(filter)],
        traces: () => [diagnostics.traces()]
    };
    const render = createRouter({
        target, root,
        resolve() {
            const requested = location.hash.slice(1) || (new URLSearchParams(location.search).has('trace') ? 'traces' : '');
            if (requested === 'jobs/failed') return {tab:'jobs', filter:'failed'};
            return {tab:Object.hasOwn(pages, requested) ? requested : 'overview', filter:''};
        },
        pending({tab}) {
            for (const link of links) {
                if (link.hash === '#' + tab) link.setAttribute('aria-current', 'page');
                else link.removeAttribute('aria-current');
            }
            return [el('p', {class:'ops-empty', role:'status'}, '불러오는 중…')];
        },
        load: ({tab, filter}) => pages[tab](filter),
        view: (data, {tab}) => tab === 'overview' ? overview(data) : data,
        after(_, event) {
            if (event?.type !== 'hashchange') return;
            const heading = root.querySelector('h2');
            heading?.setAttribute('tabindex', '-1');
            heading?.focus({preventScroll:true});
            heading?.scrollIntoView({block:'nearest'});
        },
        error(error) {
            if (error.status === 401 || error.status === 403) draft = null;
            return [panel(el('p', {role:'alert'}, error.message), button('다시 시도', render))];
        }
    });
    return render();
}

if (typeof window !== 'undefined') mountOperations(window);
