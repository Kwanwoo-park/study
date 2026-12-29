(() => {
    const {api, el, panel, row, caption, button, select, field, table} = Study;
    const title = name => el('h2', {}, name);
    const format = new Intl.DateTimeFormat('ko-KR', {month:'numeric',day:'numeric',hour:'2-digit',minute:'2-digit',timeZone:'Asia/Seoul',hour12:false});
    const time = at => at ? format.format(new Date(at)) : '—';
    const units = {usedBytes:'서버 메모리',rssBytes:'JVM RSS',heapBytes:'힙',nonHeapBytes:'비힙',swapBytes:'스왑',
        redisBytes:'Redis',kafkaBytes:'Kafka RSS',cpu:'CPU',sockets:'STOMP 연결'};
    const display = (name, n) => n == null ? '—' : name.endsWith('Bytes') ? (n/1048576).toFixed(1)+' MB'
        : name==='cpu' ? n.toFixed(1)+'%' : String(Math.round(n));
    function average(rows, key) {
        let weighted = 0, count = 0;
        for (const point of rows) {
            if (point[key] == null) continue;
            weighted += point[key] * point.samples;
            count += point.samples;
        }
        return count ? weighted / count : null;
    }

    function deploymentTable(newestFirst) {
        const grouped = new Map();
        for (const point of newestFirst) {
            if (!grouped.has(point.deployment)) grouped.set(point.deployment, []);
            grouped.get(point.deployment).push(point);
        }
        const keys = ['cpu','usedBytes','rssBytes','heapBytes','redisBytes','kafkaBytes'];
        const totals = Array.from(grouped, ([name, points]) => [
            name,
            ...keys.map(key => display(key, average(points, key))),
            points.reduce((sum, p) => sum + p.gcCount, 0),
            points.reduce((sum, p) => sum + p.gcMillis, 0)
        ]);
        return table(['배포 · 기동 시각', ...keys.map(key => units[key]), 'GC 횟수', 'GC ms'], totals);
    }

    function history() {
        const span = select('기간', [['1','24시간'],['7','7일'],['30','30일']], '1');
        const metric = select('지표', Object.entries(units), 'usedBytes');
        const chart = el('div');
        const builds = el('div');
        let rows = [], revision = 0;
        function draw() {
            const key = metric.value;
            const data = rows.filter(p=>p[key]!=null);
            if (!data.length) { chart.replaceChildren(caption('선택한 지표의 표본이 없습니다.')); return; }
            const high = Math.max(...data.map(p=>p[key]));
            const canvas = el('canvas',{width:1050,height:170,style:'width:100%;height:145px',role:'img','aria-label':units[key]+' 시간별 추이'});
            const ctx=canvas.getContext('2d');
            const end = Date.now(), width = Number(span.value)*86400000;
            ctx.lineWidth=2.5;
            let prev=null;
            for(const p of rows) {
                if(p[key]==null) {prev=null;continue;}
                const x=1042*(1-(end-p.sampledAt)/width)+4;
                const y=164-156*p[key]/Math.max(high,1);
                if(prev && p.deployment!==prev.deployment) {
                    ctx.fillStyle='#e89437'; ctx.fillRect(x,0,2,170);
                } else if(prev && p.sampledAt-prev.sampledAt < (prev.hourly ? 7500000 : 690000)) {
                    ctx.beginPath();ctx.strokeStyle='#298cc7';ctx.moveTo(prev.x,prev.y);ctx.lineTo(x,y);ctx.stroke();
                }
                ctx.fillStyle='#298cc7';ctx.fillRect(x-2,y-2,4,4);
                prev={...p,x,y};
            }
            chart.replaceChildren(caption('최근 '+display(key,data.at(-1)[key])+' · 평균 '+display(key,average(data,key))+' · 최대 '+display(key,high)),
                canvas,caption(time(end-width)+' → '+time(end)+' (한국 시간) · 주황선은 배포 변경'));
        }
        async function load() {
            const ticket = ++revision;
            rows = [];
            metric.disabled = true;
            builds.replaceChildren();
            chart.replaceChildren(caption('자원 추이를 불러오는 중…'));
            try {
                const list = await api('/admin/resources?days='+span.value);
                if (ticket !== revision) return;
                builds.replaceChildren(deploymentTable(list));
                rows = [...list].reverse();
                metric.disabled = false;
                draw();
            } catch (error) {
                if (ticket === revision) chart.replaceChildren(caption(error.message), button('다시 시도', load));
            }
        }
        span.onchange=load;
        metric.onchange=draw;
        load();
        return panel(row(title('자원 추이'),span,metric,button('새로고침',load)),chart,
            caption('최근 하루는 5분 간격, 이전은 시간별 평균입니다. — 표시는 미측정입니다.'),
            title('배포별 자원 평균 · GC 합계'),builds);
    }

    const metrics = entries => el('div', {class:'ops-metrics'}, entries.map(([name, value]) =>
        el('div', {}, el('span', {}, name), el('strong', {}, value))));
    const badge = (label, tone = '') => el('span', {class:'ops-badge '+tone}, label);
    const empty = message => el('p', {class:'ops-empty'}, message);

    function jobs(initialFilter) {
        const states = ['실행 중','실패','부분 실패','성공','대기'];
        const tones = {'실패':'is-bad','부분 실패':'is-warn','성공':'is-good'};
        const search = field('작업 이름 검색', {type:'search'});
        const status = select('작업 상태', [['','전체 상태'], ['failed','직전 실패·부분 실패'],
            ...states.map(s => [s,s])], '');
        status.classList.add('ops-job-state');
        if (initialFilter === 'failed') status.value = 'failed';
        const summary = el('div');
        const feedback = el('div', {role:'status'});
        const body = el('div', {}, caption('예약 작업을 불러오는 중…'));
        const pending = new Set();
        let data, revision = 0;

        const lastFailed = job => Boolean(job.last?.error || job.last?.failed);
        function lastResult(job) {
            if (!job.last) return '대기';
            if (!lastFailed(job)) return '성공';
            return job.last.failed && job.last.succeeded ? '부분 실패' : '실패';
        }
        function state(job) {
            return job.running || pending.has(job.name) ? '실행 중' : lastResult(job);
        }
        function run(job) {
            if (!job.manual) return '조회만';
            const control = button('실행', async () => {
                if (state(job) === '실행 중' || !confirm(job.name+' 작업을 지금 실행할까요?')) return;
                if (!pending.size) feedback.replaceChildren();
                pending.add(job.name);
                const notice = el('div', {}, caption(job.name+' 실행 요청 중…'));
                feedback.append(notice);
                draw();
                try {
                    await api('/admin/jobs/'+encodeURIComponent(job.name), 'POST');
                    notice.replaceChildren(caption(job.name+' 실행 요청을 처리했습니다.'));
                } catch (error) {
                    notice.replaceChildren(badge('실행 요청 실패', 'is-bad'), ' '+job.name+' · '+error.message);
                } finally {
                    if (body.isConnected) await load();
                    pending.delete(job.name);
                    draw();
                    const latest = data?.find(item => item.name === job.name);
                    if (latest?.last?.at && latest.last.at !== job.last?.at) {
                        const result = lastResult(latest);
                        notice.append(' · 최근 결과 ', badge(result, tones[result]), ' '+latest.last.millis+'ms');
                    }
                }
            });
            control.setAttribute('aria-label', job.name+' 수동 실행');
            control.disabled = state(job) === '실행 중';
            return control;
        }
        function jobRow(job) {
            const {name, last, failures} = job;
            const current = state(job);
            const errors = failures.length ? el('details', {}, el('summary', {}, failures.length+'건 보기'),
                failures.map(r => el('div', {}, time(r.at)+' '+r.error))) : '—';
            const previous = lastResult(job);
            const indicator = current === '실행 중' && lastFailed(job)
                ? row(badge(current), badge('직전 '+previous, tones[previous]))
                : badge(current, tones[current]);
            return [name, indicator, time(last?.at),
                last?.total ? [last.total,last.succeeded,last.failed].join(' / ') : '—',
                last ? last.millis+'ms' : '—', time(job.next), run(job), errors];
        }
        function draw() {
            if (!data) return;
            const query = search.value.trim().toLowerCase();
            const previousFailures = status.value === 'failed';
            const matches = data.filter(job => (previousFailures ? lastFailed(job) : !status.value || state(job) === status.value)
                && job.name.toLowerCase().includes(query));
            const headers = ['작업','상태','마지막 실행','대상 / 성공 / 실패','소요','다음 실행','수동 실행','최근 오류'];
            let noMatches = '조건에 맞는 작업이 없습니다.';
            if (!data.length) noMatches = '등록된 예약 작업이 없습니다.';
            else if (previousFailures && !query) noMatches = '직전 실행에 실패한 작업이 없습니다.';
            summary.replaceChildren(metrics(states.map(s => [s, data.filter(job => state(job) === s).length+'개'])));
            body.replaceChildren(caption('전체 '+data.length+'개 중 '+matches.length+'개 표시'
                    +(previousFailures ? ' · 부분 실패와 재실행 중인 작업을 포함합니다.' : '')),
                matches.length ? table(headers, matches.map(jobRow)) : empty(noMatches));
        }
        async function load() {
            const ticket = ++revision;
            try {
                const result = await api('/admin/jobs');
                if (ticket !== revision) return;
                data = result;
                draw();
            } catch (error) {
                if (ticket !== revision) return;
                data = null;
                summary.replaceChildren();
                body.replaceChildren(empty(error.message), button('다시 시도', load));
            }
        }
        search.oninput = status.onchange = draw;
        load();
        return panel(row(title('스케줄러'),button('새로고침',load)),
            caption('서버 기동 이후 · 한국 시간 · 작업별 최근 오류 최대 10건 · 같은 작업은 30초마다 한 번 수동 실행할 수 있습니다.'),
            summary, el('div', {class:'ops-tools'}, search, status, button('필터 초기화', () => {
                search.value = status.value = '';
                draw();
            })), feedback, body);
    }

    const failed = step => step.result === 'FAILED' || step.result === 'DEAD_LETTER';
    function traceSummary(steps) {
        const start = steps[0].startedAt;
        const end = Math.max(...steps.map(step => step.startedAt + step.elapsedMs));
        return metrics([['조회 단계', steps.length+'건'], ['기록 구간', (end-start)+'ms'],
            ['실패·최종 실패', steps.filter(failed).length+'건'],
            ['재시도', steps.filter(step => step.result === 'RETRY').length+'건']]);
    }
    function traces() {
        const id = field('요청 ID (X-Study-Request)', {value:new URLSearchParams(location.search).get('trace') || '',
            maxlength:36, autocomplete:'off', spellcheck:'false', 'aria-describedby':'ops-trace-hint'});
        const hint = el('div', {id:'ops-trace-hint', role:'status', class:'studio-caption'});
        const body = el('div');
        let revision = 0, requested = '';
        id.oninput = () => {
            id.removeAttribute('aria-invalid');
            hint.textContent = id.value.trim() === requested ? ''
                : id.value.trim() ? '입력한 ID가 아직 적용되지 않았습니다. 조회를 누르거나 Enter 키를 누르세요.'
                : '조회하면 최근 50단계가 표시됩니다.';
        };

        async function copy(code) {
            try {
                await navigator.clipboard.writeText(code);
                Study.notify('요청 ID를 복사했습니다.');
            } catch {
                if (id.value === code) {
                    id.focus();
                    id.select();
                    Study.notify('선택된 요청 ID를 직접 복사해 주세요.');
                } else Study.notify('조회 결과에 표시된 요청 ID를 직접 복사해 주세요.');
            }
        }
        function choose(code) {
            const control = button(code.slice(0,8)+'…', () => load(code));
            control.setAttribute('aria-label', '요청 '+code+' 조회');
            control.title = code;
            return control;
        }
        function show(code, {steps, dropped, storageErrors}) {
            body.replaceChildren(code
                ? row(caption('조회한 요청 ID'), el('strong', {}, code), button('ID 복사', () => copy(code)),
                    button('다시 조회', () => load(code)))
                : row(el('h3', {}, '최근 기록'), caption('요청 ID를 누르면 해당 요청의 단계별 기록을 볼 수 있습니다.')));
            const storage = caption('현재 서버의 버퍼 초과 '+dropped+'건 · 저장 실패 배치에 포함된 단계 '+storageErrors+'건');
            if (dropped || storageErrors) body.append(row(badge('기록 누락 가능', 'is-warn'), storage));
            else body.append(storage);
            if (!steps.length) {
                body.append(empty('기록이 없습니다. 저장까지 15초 이상 걸릴 수 있습니다.'));
                return;
            }
            const start = steps[0].startedAt;
            if (code) body.append(traceSummary(steps),
                caption(time(start)+' 시작 (한국 시간) · 기록 구간은 조회된 첫 시작부터 가장 늦은 종료까지입니다.'));
            const headers = code ? ['단계','시작 기준','결과','소요'] : ['요청 ID','한국 시간','단계','결과','소요'];
            body.append(table(headers, steps.map(step => {
                const fields = code ? [step.stage, '+'+(step.startedAt-start)+'ms']
                    : [choose(step.traceId), time(step.startedAt), step.stage];
                const tone = failed(step) ? 'is-bad' : step.result === 'RETRY' ? 'is-warn' : step.result === 'OK' ? 'is-good' : '';
                return [...fields, badge(step.result, tone), step.elapsedMs+'ms'];
            })));
        }
        async function load(code) {
            if (code && !/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(code)) {
                id.setAttribute('aria-invalid', 'true');
                hint.replaceChildren(badge('요청 ID 형식을 확인해 주세요.', 'is-bad'), ' X-Study-Request의 36자 값을 입력하세요.');
                id.focus();
                return;
            }
            const ticket = ++revision;
            requested = id.value = code;
            id.removeAttribute('aria-invalid');
            hint.textContent = '';
            body.replaceChildren(caption(code ? '요청 '+code+' 조회 중…' : '최근 기록을 불러오는 중…'));
            try {
                const data = await api('/admin/traces'+(code ? '?id='+encodeURIComponent(code) : ''));
                if (ticket === revision) show(code, data);
            } catch (error) {
                if (ticket === revision) body.replaceChildren(caption(code ? '요청 '+code : '최근 기록'),
                    empty(error.message), button('다시 시도', () => load(code)));
            }
        }
        const search = () => load(id.value.trim());
        id.onkeydown = event => {
            if (event.key === 'Enter' && !event.isComposing) {
                event.preventDefault();
                search();
            }
        };
        search();
        return panel(title('요청 추적'),
            el('div', {class:'ops-tools'}, id, button('조회', search, 'primary'), button('최근 50단계', () => load(''))),
            hint, caption('24시간 · Outbox 연동 요청과 API 오류 중심 · ID당 최대 250단계 · WebSocket 성공은 서버 전송 기준입니다.'), body);
    }
    window.adminDiagnostics = {resources: history, jobs, traces};
})();
