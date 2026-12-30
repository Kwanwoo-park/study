const systemStatusRefresh = 30_000;
const systemTime = new Intl.DateTimeFormat('ko-KR', {hour: '2-digit', minute: '2-digit', second: '2-digit', hourCycle: 'h23'});
const systemElement = name => document.getElementById('system-' + name);

function setSystemText(name, value) {
    systemElement(name).textContent = value;
}

function mergeSystemReadings(previous, response) {
    if (response.resourceHistory) return response;
    const recentHistory = response.since != null && previous?.sampledAt === response.since
        ? previous.recentHistory.filter(point => point.sampledAt >= response.sampledAt - 60_000).concat(response.recentHistory)
        : response.recentHistory;
    return {...previous, ...response, recentHistory};
}

// Keep the slower queue, presence and deployment queries out of the one-second refresh.
function systemPoller(onData, onError) {
    let active = false, live = true, busy = false;
    let timer, latest, nextSummary = 0;

    function schedule(delay) {
        clearTimeout(timer);
        if (active && !busy) timer = setTimeout(poll, Math.max(0, delay));
    }

    async function poll() {
        if (!active || busy) return;
        busy = true;
        const start = Date.now();
        const summary = start >= nextSummary;
        let retry = false;
        try {
            const url = summary ? '/api/admin/system/status' : '/api/admin/system/performance?since=' + latest.sampledAt;
            const data = await readJson(url);
            if (!active) return;
            if (data.result !== 1 || !Number.isFinite(data.sampledAt)) throw new Error('서버 상태 조회 실패');
            latest = mergeSystemReadings(latest, data);
            onData(latest, summary);
            if (summary) nextSummary = start + systemStatusRefresh;
        } catch (error) {
            retry = true;
            if (active) onError(error);
        } finally {
            busy = false;
            schedule(retry ? 5000 : (live ? start + 1000 : nextSummary) - Date.now());
        }
    }

    return (enabled, realtime) => {
        if (enabled === active && live === realtime) return;
        active = enabled;
        live = realtime;
        schedule(live ? 0 : nextSummary - Date.now());
    };
}

function formatUsagePercent(value) {
    return Number.isFinite(value) ? value + '%' : '—';
}

function usageBytes(value) {
    if (!Number.isFinite(value) || value < 0) return '—';
    const units = ['B', 'KB', 'MB', 'GB', 'TB', 'PB'];
    let index = 0;
    while (value >= 1024 && index < units.length - 1) {
        value /= 1024;
        index++;
    }
    return Number(value.toFixed(index && value < 100 ? 1 : 0)) + ' ' + units[index];
}

function resourceSeries(history, key, end, interval, scale = 100) {
    const windowMs = interval * 60;
    const start = end - windowMs;
    const points = [];
    let line = '', fill = '', segment = '', firstX;
    let last;
    function closeSegment() {
        if (segment) fill += segment + 'V200H' + firstX + 'Z';
        segment = '';
    }
    for (const row of history) {
        if (row.sampledAt < start || row.sampledAt > end) continue;
        const value = row[key];
        if (!Number.isFinite(value) || value < 0 || value > scale) {
            closeSegment();
            continue;
        }
        if (last && row.sampledAt - last.time > interval * 1.8) closeSegment();
        const x = +((row.sampledAt - start) / windowMs * 1000).toFixed(2);
        const y = +(200 - value / scale * 200).toFixed(2);
        if (!segment) firstX = x;
        const command = (segment ? 'L' : 'M') + x + ' ' + y;
        line += command;
        segment += command;
        last = {x, y, time: row.sampledAt, value, process: row.processPercent};
        points.push(last);
    }
    closeSegment();
    return {line, fill, points};
}

function resourceView(data, seconds) {
    const {cpu, memory, disk, jvm, redis} = data;
    const history = seconds === 60 ? data.recentHistory : data.resourceHistory;
    const interval = seconds === 60 ? 1000 : systemStatusRefresh;
    const end = history.at(-1)?.sampledAt ?? data.sampledAt;
    const series = key => resourceSeries(history, key, end, interval);
    const cpuSeries = series('cpuPercent');
    const loads = cpuSeries.points.map(point => point.value);
    const average = loads.length ? Math.round(loads.reduce((a, b) => a + b) / loads.length * 10) / 10 : null;
    const bytes = usageBytes;
    const capacity = (a, b) => bytes(a) + ' / ' + bytes(b);
    const redisHistory = redis?.available ? (redis.history ?? []) : [];
    const redisPeak = Math.max(0, ...redisHistory.map(point => point.usedBytes ?? 0));
    const redisScale = 2 ** Math.ceil(Math.log2(Math.max(redisPeak, 1)));
    const memoryKnown = Number.isFinite(memory.usedPercent);
    const diskKnown = disk.totalBytes > 0 && Number.isFinite(disk.usedPercent);
    return {
        cpu: {
            spec: '논리 프로세서 ' + cpu.cores + '개',
            reading: formatUsagePercent(cpu.systemPercent), capacity: '앱 ' + formatUsagePercent(cpu.processPercent),
            legend: '이용률', chart: cpuSeries, process: series('processPercent'),
            values: {'이용률': formatUsagePercent(cpu.systemPercent), '앱 프로세스': formatUsagePercent(cpu.processPercent),
                'JVM 스레드': jvm.threads ?? '—'},
            facts: {'평균 이용률': formatUsagePercent(average), '최대 이용률': formatUsagePercent(Math.max(...loads)),
                '가동 시간': jvm.uptime}
        },
        memory: {
            spec: bytes(memory.totalBytes), composition: memory.usedPercent,
            reading: formatUsagePercent(memory.usedPercent), capacity: memoryKnown ? capacity(memory.usedBytes, memory.totalBytes) : '',
            legend: '메모리 사용률', chart: series('memoryPercent'),
            values: {'사용 중': memoryKnown ? bytes(memory.usedBytes) : '—',
                [memory.basis === 'available' ? '사용 가능' : '여유']: memoryKnown ? bytes(memory.availableBytes) : '—',
                '사용률': formatUsagePercent(memory.usedPercent)},
            facts: {'캐시': bytes(memory.cacheBytes), '스왑 사용량': memory.swapUsedBytes == null ? '—' : capacity(memory.swapUsedBytes, memory.swapTotalBytes),
                '전체 메모리': bytes(memory.totalBytes)}
        },
        disk: {
            spec: diskKnown ? '전체 ' + bytes(disk.totalBytes) : '측정 불가',
            reading: diskKnown ? formatUsagePercent(disk.usedPercent) : '—',
            capacity: diskKnown ? capacity(disk.usedBytes, disk.totalBytes) : '',
            legend: '저장 공간 사용률', chart: series('diskPercent'), composition: diskKnown ? disk.usedPercent : null,
            warning: diskKnown && disk.usedPercent >= 80,
            values: {'사용 중': diskKnown ? bytes(disk.usedBytes) : '—', '여유': diskKnown ? bytes(disk.totalBytes - disk.usedBytes) : '—',
                '사용률': diskKnown ? formatUsagePercent(disk.usedPercent) : '—'},
            facts: {'측정 대상': '서버 루트 볼륨', '주의 기준': '80%'}
        },
        heap: {
            spec: '최대 ' + bytes(jvm.heapMaxBytes), composition: jvm.heapUsedPercent,
            reading: formatUsagePercent(jvm.heapUsedPercent), capacity: capacity(jvm.heapUsedBytes, jvm.heapMaxBytes),
            legend: '최대 힙 대비 사용률', chart: series('heapPercent'),
            values: {'사용 중': bytes(jvm.heapUsedBytes), '확보됨': bytes(jvm.heapCommittedBytes), '사용률': formatUsagePercent(jvm.heapUsedPercent)},
            facts: {'비힙 메모리': bytes(jvm.nonHeapUsedBytes), '누적 GC 횟수': jvm.gcCount + '회',
                '누적 GC 시간': (jvm.gcMillis / 1000).toFixed(1) + '초'}
        },
        redis: {
            spec: '서비스 인스턴스', reading: redis?.available ? bytes(redis.usedBytes) : '측정 불가',
            capacity: redis?.available ? 'RSS ' + bytes(redis.rssBytes) : '',
            legend: '메모리 사용량', scale: redis?.available ? bytes(redisScale) : '—',
            chart: resourceSeries(redisHistory, 'usedBytes', redis?.sampledAt, systemStatusRefresh, redisScale),
            values: {'사용 중': bytes(redis?.usedBytes), '물리 메모리 (RSS)': bytes(redis?.rssBytes)},
            facts: {'30분 최대 사용량': redis?.available ? bytes(redisPeak) : '—',
                '최근 측정': redis?.available ? systemTime.format(redis.sampledAt) : '—'}
        }
    };
}

function plotResource(graph, series) {
    graph.querySelector('.plot-line').setAttribute('d', series.line);
    graph.querySelector('.plot-fill').setAttribute('d', series.fill);
}

function showResourceValues(id, values) {
    const list = systemElement(id);
    const entries = Object.entries(values);
    if (list.children.length !== entries.length) {
        list.replaceChildren(...entries.map(() => {
            const row = document.createElement('div');
            row.append(document.createElement('dt'), document.createElement('dd'));
            return row;
        }));
    }
    entries.forEach(([label, value], i) => {
        const row = list.children[i];
        row.firstElementChild.textContent = label;
        row.lastElementChild.textContent = value;
    });
}

function drawSystemSummary({traffic, queues, deployment, mobileFeatures, schemaVersion, apiMetrics}) {
    renderDeployment(deployment);
    if (apiMetrics) renderApiSummary(apiMetrics, mobileFeatures, schemaVersion);
    setSystemText('sessions', traffic.activeSessions == null ? '측정 불가' : traffic.activeSessions + '명');
    const chats = traffic.activeChatParticipants == null ? '—' : traffic.activeChatParticipants + '건';
    setSystemText('websockets', '채팅 참여 ' + chats + ' · STOMP 연결 ' + traffic.activeWebSockets + '개');
    setSystemText('queue', 'Kafka ' + queues.kafkaPending + '건');
    setSystemText('rooftop', '옥상 경기 저장 대기 ' + (queues.rooftopPending ?? 0) + '건');
    setSystemText('failed', 'Kafka 실패 ' + queues.kafkaDeadLetters + '건');
}

window.addEventListener('DOMContentLoaded', () => {
    const tabs = [...document.querySelectorAll('.performance-tabs [role="tab"]')];
    const panel = systemElement('detail');
    const graph = systemElement('graph');
    const cursor = systemElement('cursor');
    const range = systemElement('window');
    const pause = systemElement('pause');
    const error = systemElement('status-error');
    const wide = window.matchMedia('(min-width: 992px)');
    let selected = 'cpu', seconds = 60, paused = false;
    let latest, overview, view, cursorX;

    function updateState() {
        const state = paused ? 'paused' : !error.hidden ? 'error' : latest ? 'live' : 'loading';
        systemElement('state').dataset.state = state;
        setSystemText('state-label', {paused: '일시 정지', error: '재시도 중', live: '최근 측정', loading: '측정 중'}[state]);
    }

    function showCursor() {
        cursor.hidden = true;
        if (cursorX == null || !view) return;
        const nearest = view.chart.points.reduce((best, point) =>
            !best || Math.abs(point.x - cursorX) < Math.abs(best.x - cursorX) ? point : best, null);
        if (!nearest || Math.abs(nearest.x - cursorX) > 14) return;
        cursor.hidden = false;
        cursor.style.left = nearest.x / 10 + '%';
        cursor.classList.toggle('flip', nearest.x > 500);
        const reading = selected === 'redis' ? usageBytes(nearest.value) : formatUsagePercent(nearest.value);
        const process = selected === 'cpu' ? '\n앱 프로세스 ' + formatUsagePercent(nearest.process) : '';
        setSystemText('tooltip', systemTime.format(nearest.time) + '\n' + view.legend + ' ' + reading + process);
    }

    function drawCharts() {
        const duration = selected === 'redis' ? 1800 : seconds;
        range.disabled = selected === 'redis';
        range.value = String(duration);
        range.title = range.disabled ? 'Redis는 30초 간격으로 수집합니다.' : '';
        setSystemText('window-label', duration === 60 ? '60초' : '30분');
        setSystemText('interval', duration === 60 ? '1초 간격' : '30초 간격');
        systemElement('process-legend').hidden = selected !== 'cpu';
        systemElement('disk-details').hidden = selected !== 'disk';
        systemElement('memory-details').hidden = selected === 'disk' || selected === 'redis';
        setSystemText('memory-details', selected === 'cpu' ? '프로세스별 CPU 보기' : '프로세스 보기');
        systemElement('redis-details').hidden = selected !== 'redis';
        if (!latest) return;

        // Keep the numeric readings and the rightmost point on the same sample.
        const snapshot = duration === 60 ? latest : overview;
        const resources = resourceView(snapshot, duration);
        for (const tab of tabs) {
            const item = resources[tab.dataset.resource];
            plotResource(tab, item.chart);
            tab.querySelector('.performance-reading').textContent = item.reading;
            tab.querySelector('.performance-capacity').textContent = item.capacity;
            tab.toggleAttribute('data-warning', !!item.warning);
        }
        view = resources[selected];
        const time = selected === 'redis' ? snapshot.redis?.sampledAt : snapshot.sampledAt;
        const updated = systemElement('status-updated');
        updated.dateTime = time ? new Date(time).toISOString() : '';
        updated.textContent = time ? systemTime.format(time) : '—';
        setSystemText('spec', view.spec);
        setSystemText('legend', view.legend);
        setSystemText('scale', view.scale ?? '100%');
        plotResource(graph, view.chart);
        graph.querySelector('.plot-process').setAttribute('d', view.process?.line ?? '');
        const points = view.chart.points;
        const dot = systemElement('last-point');
        dot.hidden = !points.length;
        if (points.length) {
            dot.style.left = points.at(-1).x / 10 + '%';
            dot.style.top = points.at(-1).y / 2 + '%';
        }
        const note = systemElement('usage-note');
        note.hidden = points.length >= 2;
        note.textContent = points.length ? '다음 측정값을 기다리는 중입니다.' : '측정 불가';
        const bar = systemElement('composition');
        bar.hidden = !Number.isFinite(view.composition);
        if (!bar.hidden) bar.firstElementChild.style.width = view.composition + '%';
        systemElement('disk-note').hidden = !view.warning;
        showResourceValues('values', view.values);
        showResourceValues('facts', view.facts);
        showCursor();
    }

    const poll = systemPoller((data, summary) => {
        latest = data;
        if (summary) {
            overview = data;
            drawSystemSummary(data);
        }
        setSystemText('uptime', data.jvm.uptime);
        setSystemText('started-at', '시작 ' + localDateTime(data.jvm.startedAt));
        drawCharts();
        error.hidden = true;
        updateState();
    }, () => {
        error.textContent = '서버 상태를 불러오지 못했습니다. 5초 뒤 다시 시도합니다.';
        error.hidden = false;
        updateState();
    });

    function refresh() {
        drawCharts();
        updateState();
        poll(!paused && !document.hidden, selected !== 'redis' && seconds === 60);
    }

    function selectTab(tab) {
        selected = tab.dataset.resource;
        for (const item of tabs) {
            item.setAttribute('aria-selected', String(item === tab));
            item.tabIndex = item === tab ? 0 : -1;
        }
        panel.dataset.resource = selected;
        panel.setAttribute('aria-labelledby', tab.id);
        setSystemText('name', tab.querySelector('strong').textContent);
        cursorX = null;
        refresh();
    }

    function orientTabs() {
        tabs[0].parentElement.setAttribute('aria-orientation', wide.matches ? 'vertical' : 'horizontal');
    }
    orientTabs();
    wide.addEventListener('change', orientTabs);
    tabs.forEach((tab, index) => {
        tab.addEventListener('click', () => selectTab(tab));
        tab.addEventListener('keydown', event => {
            const next = {ArrowLeft: index - 1, ArrowUp: index - 1, ArrowRight: index + 1, ArrowDown: index + 1,
                Home: 0, End: tabs.length - 1}[event.key];
            if (!Number.isInteger(next)) return;
            event.preventDefault();
            const target = tabs[(next + tabs.length) % tabs.length];
            selectTab(target);
            target.focus();
        });
    });
    range.addEventListener('change', () => {
        seconds = Number(range.value);
        refresh();
    });
    pause.addEventListener('click', () => {
        paused = !paused;
        pause.setAttribute('aria-pressed', String(paused));
        pause.querySelector('span').textContent = paused ? '다시 시작' : '일시 정지';
        refresh();
    });
    function inspectPoint(event) {
        const rect = graph.getBoundingClientRect();
        cursorX = (event.clientX - rect.left) / rect.width * 1000;
        showCursor();
    }
    graph.addEventListener('pointermove', inspectPoint);
    graph.addEventListener('pointerdown', inspectPoint);
    function hideCursor() {
        cursorX = null;
        cursor.hidden = true;
    }
    graph.addEventListener('pointerleave', event => {
        if (event.pointerType !== 'touch') hideCursor();
    });
    document.addEventListener('pointerdown', event => {
        if (!graph.contains(event.target)) hideCursor();
    });
    systemElement('disk-details').addEventListener('click', () => openSystemDetails('disk'));
    systemElement('memory-details').addEventListener('click', () =>
        openSystemDetails('processes', selected === 'cpu' ? 'cpu' : 'memory'));
    document.addEventListener('visibilitychange', refresh);
    refresh();
});

function renderApiSummary({routes, trend}, features, schema) {
    document.getElementById('release-info').textContent = 'DB 변경 버전 ' + schema + ' · 앱 지원 기능 ' + features.join(', ');
    document.getElementById('rate-trend').textContent = '분당 429 건수 (오래된 순)  ' + trend.map(point => point.limited).join(' · ');
    const body = document.getElementById('api-metrics');
    body.replaceChildren();
    for (const row of routes) {
        const tr = body.insertRow();
        for (const value of [row.route, row.calls, row.averageMs, row.limited, row.failed]) {
            tr.insertCell().textContent = value;
        }
    }
}

function renderDeployment(info) {
    const element = document.getElementById('admin-deployment-info');
    if (!element || !info) return;
    let version = info.commit ? info.commit.slice(0, 12) : '빌드 정보 없음';
    if (info.dirty) version += ' · 빌드 당시 미커밋 변경 포함';
    element.title = info.commit || '';
    element.textContent = `실행 버전 ${version} · 서버 시작 ${localDateTime(info.startedAt)}`;
}
