(() => {
    'use strict';
    const el = name => document.getElementById('redis-' + name);
    const missing = '—';
    const numeric = Number.isFinite;
    const number = (value, digits = 0) => numeric(value)
        ? value.toLocaleString('ko-KR', {maximumFractionDigits: digits}) : missing;
    const count = value => numeric(value) ? number(value) + '개' : missing;
    const clock = new Intl.DateTimeFormat('ko-KR', {hourCycle: 'h23', hour: '2-digit', minute: '2-digit', second: '2-digit'});
    const time = value => clock.format(value);
    const show = (name, value) => { el(name).textContent = value ?? missing; };
    let target = 'SERVICE';
    let request;
    let hasSample = false;

    function bytes(value) {
        if (!numeric(value)) return missing;
        const units = ['B', 'KiB', 'MiB', 'GiB', 'TiB'];
        let unit = 0;
        while (value >= 1024 && unit < units.length - 1) { value /= 1024; unit++; }
        return number(value, 2) + ' ' + units[unit];
    }

    function uptime(seconds) {
        if (!numeric(seconds)) return missing;
        const days = Math.floor(seconds / 86400);
        const hours = Math.floor(seconds % 86400 / 3600);
        const minutes = Math.floor(seconds % 3600 / 60);
        return (days ? days + '일 ' : '') + hours + '시간 ' + minutes + '분';
    }

    function svgNode(tag, attributes = {}) {
        const element = document.createElementNS('http://www.w3.org/2000/svg', tag);
        Object.entries(attributes).forEach(([name, value]) => element.setAttribute(name, value));
        return element;
    }

    function chart(id, history, field, format) {
        const plot = el(id + '-chart');
        const values = history.map(point => point[field]).filter(numeric);
        if (values.length < 2) {
            plot.textContent = values.length ? '다음 측정부터 추이가 표시됩니다.' : '측정 기록이 없습니다.';
            show(id + '-range', '');
            return;
        }
        const low = Math.min(...values), high = Math.max(...values);
        const start = history[0].sampledAt, end = history.at(-1).sampledAt;
        const range = time(start) + ' – ' + time(end) + ' · 최저 ' + format(low) + ' · 최고 ' + format(high);
        const svg = svgNode('svg', {viewBox: '0 0 420 120', preserveAspectRatio: 'none', role: 'img', 'aria-label': range});
        let path = '';
        let previous;
        for (const point of history) {
            const value = point[field];
            if (!numeric(value)) { previous = null; continue; }
            const x = 4 + 412 * (point.sampledAt - start) / Math.max(1, end - start);
            const y = high === low ? 60 : 112 - 104 * (value - low) / (high - low);
            // Never draw a continuous line across a failed or missed sample.
            path += (previous && point.sampledAt - previous <= 65000 ? 'L' : 'M') + x + ',' + y;
            const dot = svgNode('circle', {cx: x, cy: y, r: values.length > 25 ? 2 : 3});
            const title = svgNode('title');
            title.textContent = time(point.sampledAt) + ' · ' + format(value);
            dot.append(title);
            svg.append(dot);
            previous = point.sampledAt;
        }
        svg.prepend(svgNode('path', {d: path}));
        plot.replaceChildren(svg);
        show(id + '-range', range);
    }

    function databases(rows) {
        const list = el('databases');
        list.replaceChildren();
        if (!rows?.length) {
            const row = document.createElement('tr');
            const cell = document.createElement('td');
            cell.colSpan = 4;
            cell.textContent = rows ? '저장된 키가 없습니다.' : '키 통계를 확인할 수 없습니다.';
            row.append(cell);
            list.append(row);
        }
        let keys = 0, expires = 0;
        for (const db of rows ?? []) {
            const row = document.createElement('tr');
            const columns = ['DB ' + db.index, number(db.keys), number(db.expires), number(db.keys - db.expires)];
            for (const value of columns) {
                const cell = document.createElement('td');
                cell.textContent = value;
                row.append(cell);
            }
            list.append(row);
            keys += db.keys;
            expires += db.expires;
        }
        show('keys', rows ? count(keys) : missing);
        show('expires', '만료 설정 ' + (rows ? count(expires) : missing));
    }

    function storageStatus(name, value) {
        show(name, value === 'ok' ? '정상' : value === 'err' ? '실패' : missing);
        el(name).dataset.state = value === 'err' ? 'error' : '';
    }

    function render({sampledAt, pingMillis, stats, history = []}) {
        const {memory = {}, activity = {}, persistence = {}} = stats ?? {};
        const {hits, misses} = activity;
        const lookups = numeric(hits) && numeric(misses) ? hits + misses : null;
        show('time', '측정 시각 ' + (sampledAt ? time(sampledAt) : missing));
        show('uptime', '가동 시간 ' + uptime(stats?.uptimeSeconds));
        show('ping', numeric(pingMillis) ? number(pingMillis, 2) + ' ms' : missing);
        show('clients', count(stats?.clients));
        show('blocked', '명령 대기 ' + count(stats?.blockedClients));
        show('hit-rate', lookups ? number(100 * hits / lookups, 1) + '%' : missing);
        show('lookup', lookups === 0 ? '조회 기록 없음' : '적중 ' + number(hits) + ' / 미적중 ' + number(misses));
        show('used', bytes(memory.usedBytes));
        show('ops', numeric(activity.opsPerSecond) ? number(activity.opsPerSecond) + '건/s' : missing);
        chart('memory', history, 'usedBytes', bytes);
        chart('ops', history, 'opsPerSecond', number);

        show('max', memory.maxBytes === 0 ? '상한 미설정' : bytes(memory.maxBytes));
        show('ratio', memory.maxBytes > 0 && numeric(memory.usedBytes)
            ? number(100 * memory.usedBytes / memory.maxBytes, 1) + '%' : missing);
        show('rss', bytes(memory.rssBytes));
        show('peak', bytes(memory.peakBytes));
        show('policy', memory.policy);
        show('aof', persistence.aofEnabled == null ? missing : persistence.aofEnabled ? '사용' : '사용 안 함');
        storageStatus('write', persistence.aofEnabled ? persistence.aofWrite : null);
        storageStatus('save', persistence.rdbSave);
        show('saved-at', persistence.lastSaveSeconds > 0
            ? new Date(persistence.lastSaveSeconds * 1000).toLocaleString('ko-KR') : missing);
        show('expired', count(activity.expired));
        show('evicted', count(activity.evicted));
        show('rejected', count(activity.rejected));
        show('channels', count(stats?.pubsubChannels));
        databases(stats?.databases);
    }

    function status(state, label, message = '') {
        el('status').dataset.state = state;
        show('status', label);
        el('message').hidden = !message;
        show('message', message);
    }

    function describe({sampledAt, pingMillis, stats}) {
        if (!sampledAt) return status('', '첫 측정 중');
        if (!stats && !numeric(pingMillis)) {
            return status('error', '확인 불가', 'Redis 응답을 확인할 수 없습니다. 연결과 인증 설정을 확인해 주세요.');
        }
        if (!stats) return status('warning', '통계 조회 제한', 'PING에 응답했지만 INFO를 읽지 못했습니다. Redis 조회 권한을 확인해 주세요.');
        const warnings = [];
        if (!numeric(pingMillis)) warnings.push('PING 응답 시간을 확인하지 못했습니다.');
        if (stats.persistence.aofEnabled && stats.persistence.aofWrite === 'err') warnings.push('최근 AOF 쓰기에 실패했습니다.');
        if (stats.persistence.rdbSave === 'err') warnings.push('최근 RDB 저장에 실패했습니다.');
        if (target === 'MEMO' && (stats.persistence.aofEnabled === false ||
            (stats.memory.policy && stats.memory.policy !== 'noeviction'))) {
            warnings.push('메모 자동 저장에는 AOF 활성화와 noeviction 정책이 필요합니다.');
        }
        if (stats.memory.maxBytes > 0 && stats.memory.usedBytes >= stats.memory.maxBytes) warnings.push('메모리 사용량이 설정한 상한에 도달했습니다.');
        if (warnings.length) return status('warning', '확인 필요', warnings.join(' '));
        status('ok', '연결 정상');
    }

    function failed(message) {
        status('error', '갱신 실패', message + (hasSample ? ' 마지막 측정값을 표시합니다.' : ''));
    }

    const features = el('features');
    async function loadFeatures() {
        if (!features?.open || target !== 'SERVICE') return;
        const labels = {unread:'안 읽은 알림',groups:'알림 그룹',active:'활동',chat:'채팅',people:'팔로우 추천',interests:'관심 게시글'};
        try {
            const response = await fetch('/api/admin/redis/features',{cache:'no-store'});
            if (!response.ok) throw Error();
            const stats = Object.entries(await response.json());
            el('feature-rows').replaceChildren(...stats.map(([name,s]) => {
                const row = document.createElement('tr');
                const total = s.hits + s.misses;
                const ratio = total ? number(100*s.hits/total,1)+'%' : missing;
                for (const value of [labels[name] || name,ratio,number(s.misses),number(s.failures),bytes(s.sampleBytes)]) {
                    const cell = document.createElement('td');
                    cell.textContent = value;
                    row.append(cell);
                }
                return row;
            }));
            show('feature-status',stats.length ? '' : '아직 캐시 조회가 없습니다.');
        } catch { show('feature-status','캐시 통계를 불러오지 못했습니다.'); }
    }
    features?.addEventListener('toggle',loadFeatures);

    async function load() {
        if (request || document.hidden) return;
        const controller = new AbortController();
        request = controller;
        el('refresh').disabled = true;
        el('data').setAttribute('aria-busy', 'true');
        const timer = setTimeout(() => controller.abort(), 10000);
        try {
            const response = await fetch('/api/admin/redis/overview?target=' + target, {
                credentials: 'same-origin', cache: 'no-store', signal: controller.signal
            });
            if (controller !== request) return;
            if (response.status === 401 || response.status === 403 || response.redirected) {
                render({});
                hasSample = false;
                el('auto').checked = false;
                return status('error', '조회 제한', '관리자 계정으로 다시 로그인해 주세요.');
            }
            if (response.status === 503) return failed('서비스가 일시적으로 응답하지 않습니다. 기본 Redis 연결과 요청 제한 상태를 확인해 주세요.');
            if (response.status === 429) return failed('요청 한도를 초과했습니다. 잠시 후 다시 시도해 주세요.');
            if (!response.ok) throw new Error();
            const overview = await response.json();
            if (controller !== request) return;
            render(overview);
            describe(overview);
            loadFeatures();
            hasSample = !!overview.sampledAt;
        } catch {
            if (controller !== request) return;
            failed('통계를 불러오지 못했습니다. 잠시 후 다시 시도해 주세요.');
        } finally {
            clearTimeout(timer);
            if (controller === request) {
                request = null;
                el('refresh').disabled = false;
                el('data').setAttribute('aria-busy', 'false');
            }
        }
    }

    function select(next) {
        if (target === next) return;
        request?.abort();
        request = null;
        target = next;
        if (features) features.hidden = target !== 'SERVICE';
        hasSample = false;
        el('service').setAttribute('aria-pressed', String(target === 'SERVICE'));
        el('memo').setAttribute('aria-pressed', String(target === 'MEMO'));
        render({});
        status('', '확인 중');
        load();
    }

    el('service').addEventListener('click', () => select('SERVICE'));
    el('memo').addEventListener('click', () => select('MEMO'));
    el('refresh').addEventListener('click', load);
    function autoRefresh() { if (el('auto').checked) load(); }
    el('auto').addEventListener('change', autoRefresh);
    document.addEventListener('visibilitychange', autoRefresh);
    window.addEventListener('pageshow', event => { if (event.persisted) load(); });
    window.addEventListener('pagehide', () => {
        request?.abort();
        request = null;
    });
    setInterval(autoRefresh, 15000);
    load();
})();
