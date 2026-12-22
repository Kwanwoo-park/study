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
            const list = await api('/admin/resources?days='+span.value);
            if (ticket !== revision) return;
            builds.replaceChildren(deploymentTable(list));
            rows = [...list].reverse();
            draw();
        }
        span.onchange=()=>load().catch(Study.notify);
        metric.onchange=draw;
        load().catch(e=>chart.replaceChildren(caption(e.message)));
        return panel(row(title('자원 추이'),span,metric,button('새로고침',load)),chart,
            caption('최근 하루는 5분 간격, 이전은 시간별 평균입니다. — 표시는 미측정입니다.'),
            title('배포별 자원 평균 · GC 합계'),builds);
    }

    function jobs() {
        const body = el('div');
        function run(name) {
            return button('실행', async () => {
                if (!confirm(name+' 작업을 지금 실행할까요?')) return;
                try { await api('/admin/jobs/'+encodeURIComponent(name), 'POST'); }
                finally { await load(); }
            });
        }
        function jobRow(job) {
            const state = job.running ? '실행 중' : !job.last ? '대기' : job.last.error ? (job.last.failed && job.last.succeeded?'부분 실패':'실패') : '성공';
            const errors = job.failures.map(r => time(r.at)+' '+r.error).join(' · ');
            return [job.name, time(job.last?.at), state,job.last?.total?[job.last.total,job.last.succeeded,job.last.failed].join(' / '):'—', job.last ? job.last.millis+'ms' : '—',
                time(job.next), job.manual ? run(job.name) : '조회만', errors || '—'];
        }
        async function load() {
            const data = await api('/admin/jobs');
            const headers = ['작업','마지막 실행','상태','대상 / 성공 / 실패','소요','다음 실행','수동 실행','최근 오류'];
            body.replaceChildren(data.length ? table(headers, data.map(jobRow)) : caption('등록된 예약 작업이 없습니다.'));
        }
        load().catch(e=>body.replaceChildren(caption(e.message)));
        return panel(row(title('스케줄러'),button('새로고침',load)),caption('이 서버 기동 이후 · 작업별 최근 오류 최대 10건 · 한국 시간'),body);
    }
    function traces() {
        const id = field('X-Study-Request 또는 최근 ID 선택',{value:new URLSearchParams(location.search).get('trace')||'',maxlength:36,style:'min-width:240px'});
        const body = el('div');
        let revision = 0;
        async function load() {
            const ticket = ++revision;
            const code = id.value.trim();
            if (code && !/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(code))
                throw new Error('요청 ID 형식을 확인해 주세요.');
            const data = await api('/admin/traces'+(code?'?id='+encodeURIComponent(code):''));
            if(ticket!==revision)return;
            const start = data.steps[0]?.startedAt;
            body.replaceChildren(caption('버퍼 초과 '+data.dropped+'건 · 저장 실패 배치에 포함된 단계 '+data.storageErrors+'건 (현재 서버)'),
                data.steps.length ? table(['요청 ID',code?'시작 기준':'한국 시간','단계','결과','소요'],
                    data.steps.map(step=>[button(step.traceId.slice(0,8)+'…',()=>{id.value=step.traceId;return load();}),
                        code?'+'+(step.startedAt-start)+'ms':time(step.startedAt), step.stage, step.result, step.elapsedMs+'ms']))
                    : caption('기록이 없습니다. 저장까지 15초 이상 걸릴 수 있습니다.'));
        }
        load().catch(e=>body.replaceChildren(caption(e.message)));
        return panel(row(title('요청 추적'),id,button('조회',load),button('최근 50단계',()=>{id.value='';return load();})),
            caption('24시간 · Outbox 연동 요청과 API 오류 중심 · ID당 최대 250단계 · WebSocket 성공은 서버 전송 기준입니다.'),body);
    }
    window.adminDiagnostics = {resources: history, jobs, traces};
})();
