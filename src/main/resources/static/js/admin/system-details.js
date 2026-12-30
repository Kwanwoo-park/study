const systemDetailsState = {
    type: null, root: 'project', path: '', page: 0, request: StudyClient.latestRead(), previousFocus: null,
    processSort: 'cpu', processTimer: null
};

function systemDetailsElement(id) {
    return document.getElementById(id);
}

function diagnosticsButton(label, onClick, disabled = false) {
    const button = document.createElement('button');
    button.type = 'button';
    button.className = 'btn btn-outline-secondary btn-sm';
    button.textContent = label;
    button.disabled = disabled;
    button.addEventListener('click', onClick);
    return button;
}

function diagnosticsMessage(message, error = false) {
    const content = systemDetailsElement('system-details-content');
    content.replaceChildren();
    const paragraph = document.createElement('p');
    paragraph.className = error ? 'admin-diagnostics-error' : 'admin-diagnostics-empty';
    paragraph.textContent = message;
    content.append(paragraph);
}

function openSystemDetails(type, processSort = 'cpu') {
    const overlay = systemDetailsElement('system-details');
    stopDetailsRefresh();
    systemDetailsState.previousFocus = document.activeElement;
    systemDetailsState.type = type;
    systemDetailsState.root = 'project';
    systemDetailsState.path = '';
    systemDetailsState.page = 0;
    systemDetailsState.processSort = processSort;
    systemDetailsElement('system-details-controls').replaceChildren();
    overlay.hidden = false;
    systemDetailsElement('system-details-title').textContent = type === 'processes' ? '실행 중인 프로세스' : '설치 프로그램 · 파일';
    systemDetailsElement('system-details-description').textContent = type === 'processes'
        ? '전체 CPU 용량을 100%로 표시합니다. 3초마다 자동 갱신됩니다.'
        : '조회 경로를 선택해 파일 이름·크기·수정 시각을 확인할 수 있습니다. 폴더 용량은 재귀 계산하지 않습니다.';
    systemDetailsElement('system-details-close').focus();
    if (type === 'processes') renderProcessControls();
    diagnosticsMessage('불러오는 중입니다.');
    loadSystemDetails();
}

function stopDetailsRefresh() {
    if (systemDetailsState.processTimer !== null) clearTimeout(systemDetailsState.processTimer);
    systemDetailsState.processTimer = null;
    systemDetailsState.request.cancel();
}

function closeSystemDetails() {
    stopDetailsRefresh();
    systemDetailsState.type = null;
    systemDetailsElement('system-details').hidden = true;
    if (systemDetailsState.previousFocus?.isConnected) systemDetailsState.previousFocus.focus();
}

async function loadSystemDetails(diskLocation = systemDetailsState) {
    const processes = systemDetailsState.type === 'processes';
    if (processes) {
        stopDetailsRefresh();
        if (document.hidden) return;
    } else diagnosticsMessage('불러오는 중입니다.');
    const signal = systemDetailsState.request.start();
    const query = new URLSearchParams({root: diskLocation.root, path: diskLocation.path, page: String(diskLocation.page)});
    const url = processes ? '/api/admin/system/processes?sort=' + systemDetailsState.processSort : `/api/admin/system/disk?${query}`;
    try {
        const data = await StudyClient.getJson(url, {signal});
        if (signal.aborted || systemDetailsElement('system-details').hidden) return;
        if (processes) {
            renderSystemProcesses(data.process);
            systemDetailsState.processTimer = setTimeout(loadSystemDetails, 3000);
        } else renderSystemDisk(data);
    } catch (error) {
        if (!signal.aborted && error.name !== 'AbortError') {
            if (processes) systemDetailsElement('system-process-summary').textContent = '새로고침을 눌러 다시 시도하세요.';
            diagnosticsMessage(error.status || !error.message ? '상세 정보를 불러오지 못했습니다.' : error.message, true);
        }
    } finally {
        systemDetailsState.request.finish(signal);
    }
}

function createDiagnosticsRow(cells, heading = false) {
    const row = document.createElement('div');
    row.className = `admin-diagnostics-row${heading ? ' is-heading' : ''}`;
    cells.forEach(value => {
        const cell = document.createElement('span');
        cell.textContent = value;
        row.append(cell);
    });
    return row;
}

function renderProcessControls() {
    const sort = document.createElement('select');
    sort.className = 'custom-select custom-select-sm admin-diagnostics-root';
    sort.setAttribute('aria-label', '프로세스 정렬 기준');
    for (const [value, label] of [['cpu', 'CPU 사용률순'], ['memory', '메모리 사용량순']]) {
        const option = document.createElement('option');
        option.value = value;
        option.textContent = label;
        sort.append(option);
    }
    sort.value = systemDetailsState.processSort;
    const summary = document.createElement('span');
    summary.id = 'system-process-summary';
    sort.addEventListener('change', () => {
        systemDetailsState.processSort = sort.value;
        systemDetailsElement('system-details-content').scrollTop = 0;
        loadSystemDetails();
    });
    systemDetailsElement('system-details-controls').append(sort, summary, diagnosticsButton('새로고침', () => loadSystemDetails()));
}

function renderSystemProcesses({totalCount, processes, cpuWindowMillis, cores, sampledAt}) {
    const measuring = cpuWindowMillis === 0;
    const interval = measuring ? 'CPU 첫 측정 중' : `최근 ${(cpuWindowMillis / 1000).toFixed(1)}초 평균`;
    systemDetailsElement('system-details-description').textContent =
        `가용 CPU ${cores}개 전체가 100%입니다. 3초마다 갱신하며 측정할 수 없는 값은 —로 표시합니다.`;
    systemDetailsElement('system-process-summary').textContent =
        `전체 ${totalCount}개 중 상위 ${processes.length}개 · ${interval} · ${systemTime.format(sampledAt)}`;
    const content = systemDetailsElement('system-details-content');
    if (!processes.length) return diagnosticsMessage('실행 중인 프로세스가 없습니다.');
    const {el} = StudyUI;
    const headings = ['PID', '프로세스', 'CPU', '메모리'].map((label, index) => el('th', {
        scope: 'col', 'aria-sort': index === (systemDetailsState.processSort === 'cpu' ? 2 : 3) ? 'descending' : null
    }, label));
    const rows = processes.map(process => el('tr', {},
        el('td', {}, String(process.pid)), el('td', {}, process.name),
        el('td', {}, measuring ? '…' : formatUsagePercent(process.cpuPercent)),
        el('td', {}, formatBytes(process.memoryBytes))));
    const top = content.scrollTop;
    content.replaceChildren(el('table', {class: 'admin-process-table', 'aria-label': '실행 중인 프로세스'},
        el('thead', {}, el('tr', {}, headings)), el('tbody', {}, rows)));
    content.scrollTop = top;
}

function renderSystemDisk({disk}) {
    const {root, path, page} = disk;
    Object.assign(systemDetailsState, {root, path, page});
    renderDiskControls(disk);

    const content = systemDetailsElement('system-details-content');
    content.replaceChildren();
    if (!disk.entries.length && disk.totalCount === 0) {
        diagnosticsMessage('이 폴더는 비어 있습니다.');
        return;
    }

    const list = document.createElement('div');
    list.className = 'admin-diagnostics-list admin-diagnostics-files';
    list.append(createDiagnosticsRow(['이름', '크기', '수정 시각'], true));
    for (const entry of disk.entries) {
        list.append(createDiskEntry(entry, disk));
    }
    content.append(list, createDiskPaging(disk));
}

function renderDiskControls({root, path, roots}) {
    const controls = systemDetailsElement('system-details-controls');
    controls.replaceChildren();
    const select = document.createElement('select');
    select.className = 'custom-select custom-select-sm admin-diagnostics-root';
    select.setAttribute('aria-label', '조회 경로');
    for (const choice of roots) {
        const option = document.createElement('option');
        option.value = choice.id;
        option.textContent = choice.label;
        select.append(option);
    }
    select.value = root;
    select.addEventListener('change', () => {
        const nextRoot = select.value;
        select.value = root;
        loadSystemDetails({root: nextRoot, path: '', page: 0});
    });

    const back = diagnosticsButton('상위 폴더', () => {
        const parentPath = path.split('/').slice(0, -1).join('/');
        loadSystemDetails({root, path: parentPath, page: 0});
    }, !path);
    const currentPath = document.createElement('span');
    currentPath.className = 'admin-diagnostics-path';
    currentPath.textContent = `/${path}`;
    controls.append(select, back, currentPath, diagnosticsButton('새로고침', () => loadSystemDetails()));
}

function createDiskEntry(entry, {root, path}) {
    const row = createDiagnosticsRow([
        `${entry.directory ? '📁 ' : '📄 '}${entry.name}`,
        entry.directory ? '폴더' : formatBytes(entry.sizeBytes),
        entry.modifiedAt ? new Date(entry.modifiedAt).toLocaleString('ko-KR') : '-'
    ]);
    if (!entry.directory) return row;

    row.classList.add('is-directory');
    row.tabIndex = 0;
    row.setAttribute('role', 'button');
    const navigate = () => {
        const childPath = path ? `${path}/${entry.name}` : entry.name;
        loadSystemDetails({root, path: childPath, page: 0});
    };
    row.addEventListener('click', navigate);
    row.addEventListener('keydown', event => {
        if (event.key !== 'Enter' && event.key !== ' ') return;
        event.preventDefault();
        navigate();
    });
    return row;
}

function createDiskPaging({root, path, page, totalCount, pageSize}) {
    const totalPages = Math.max(1, Math.ceil(totalCount / pageSize));
    const paging = document.createElement('div');
    paging.className = 'admin-diagnostics-paging';
    paging.append(
        diagnosticsButton('이전', () => loadSystemDetails({root, path, page: page - 1}), page === 0),
        document.createTextNode(`${page + 1} / ${totalPages} · ${totalCount}개`),
        diagnosticsButton('다음', () => loadSystemDetails({root, path, page: page + 1}),
            (page + 1) * pageSize >= totalCount)
    );
    return paging;
}

systemDetailsElement('system-details-close').addEventListener('click', closeSystemDetails);
systemDetailsElement('system-details').addEventListener('click', event => {
    if (event.target.id === 'system-details') closeSystemDetails();
});
document.addEventListener('keydown', event => {
    if (event.key === 'Escape' && !systemDetailsElement('system-details').hidden) closeSystemDetails();
});
document.addEventListener('visibilitychange', () => {
    if (systemDetailsState.type !== 'processes') return;
    if (document.hidden) stopDetailsRefresh();
    else loadSystemDetails();
});
