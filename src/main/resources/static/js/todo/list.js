document.addEventListener('DOMContentLoaded', function() {
    const root = document.getElementById('personal-tasks');
    const form = document.getElementById('todoCreateForm');
    const content = document.getElementById('todoContent');
    const firstDate = document.getElementById('todoDueDate');
    const endDate = document.getElementById('todoEndDate');
    const scheduleType = document.getElementById('todoFrequency');
    const dueFilter = document.getElementById('todoDueFilter');
    const message = document.getElementById('todoMessage');
    const schedule = document.getElementById('todoSchedule');
    const scheduleLabel = document.getElementById('todoScheduleLabel');
    if (typeof location !== 'undefined') {
        const params = new URLSearchParams(location.search);
        const initialDue = params.get('due');
        const day = params.get('date');
        if (/^\d{4}-\d{2}-\d{2}$/.test(day) && !params.has('task') &&
                !Number.isNaN(Date.parse(day)) && new Date(day).toISOString().slice(0,10) === day) {
            firstDate.value = day;
            schedule.open = true;
        }
        if (['TODAY', 'OVERDUE'].includes(initialDue)) dueFilter.value = initialDue;
    }
    const sections = [createSection('todoPending', false), createSection('todoCompleted', true)];
    let mutating = false;

    function createSection(prefix, completed) {
        return {
            completed, page: 0, totalPages: 0, loading: false, loadFailed: false, generation: 0, controller: null,
            list: document.getElementById(`${prefix}List`),
            empty: document.getElementById(`${prefix}Empty`),
            count: document.getElementById(`${prefix}Count`),
            previous: document.getElementById(`${prefix}Previous`),
            next: document.getElementById(`${prefix}Next`),
            pagination: document.getElementById(`${prefix}Pagination`),
            pageNumber: document.getElementById(`${prefix}PageNumber`),
            retry: document.getElementById(`${prefix}Retry`),
        };
    }

    function isLoading() {
        return sections.some(section => section.loading);
    }

    function updateControls() {
        const busy = isLoading() || mutating;
        root.setAttribute('aria-busy', String(busy));
        root.querySelectorAll('button, input, select').forEach(element => { element.disabled = busy; });
        sections.forEach(section => {
            section.pagination.hidden = section.totalPages <= 1 || section.loadFailed;
            section.previous.disabled = busy || section.loadFailed || section.page === 0;
            section.next.disabled = busy || section.loadFailed || section.page + 1 >= section.totalPages;
        });
    }

    function showMessage(text, error = false) {
        message.textContent = text;
        message.className = text ? `todo-message alert ${error ? 'alert-danger' : 'alert-info'}` : 'todo-message';
    }

    async function requestJson(url, options = {}) {
        const response = await fetch(url, { credentials: 'include', cache: 'no-store', ...options });
        if (response.status === 401) throw new Error('로그인이 만료되었습니다. 다시 로그인해 주세요.');
        let body;
        try {
            body = await response.json();
        } catch (error) {
            throw new Error('서버 응답을 확인할 수 없습니다. 잠시 후 다시 시도해 주세요.');
        }
        if (!response.ok) throw new Error(body.message || '요청을 처리하지 못했습니다.');
        return body;
    }

    function button(text, className, action) {
        const element = document.createElement('button');
        element.type = 'button';
        element.className = className;
        element.textContent = text;
        element.addEventListener('click', action);
        return element;
    }

    function periodLabel(start, end) {
        const days = (Date.parse(end) - Date.parse(start)) / 86400000 + 1;
        return start + ' ~ ' + end + ' · ' + days + '일';
    }

    function syncDateFields(type, first, last, caption, endField) {
        const range = type === 'RANGE';
        const repeat = type === 'DAILY' || type === 'WEEKLY';
        caption.textContent = range ? '시작일' : repeat ? '첫 마감일' : '마감일 (선택)';
        first.required = range || repeat;
        endField.hidden = !range;
        last.required = range;
        last.min = first.value || first.min;
        if (!range) last.value = '';
    }

    function datePayload(first, last) {
        if (!last) return {dueDate: first.value || null};
        if (!first.value || !last.value || last.value < first.value) {
            showMessage(!first.value || !last.value ? '시작일과 종료일을 선택해주세요.' : '종료일은 시작일보다 빠를 수 없습니다.', true);
            (first.value ? last : first).focus();
            return null;
        }
        return {startDate: first.value, dueDate: last.value};
    }

    function createRow(todo, prefix = 'todo-') {
        const row = document.createElement('li');
        row.className = `todo-row${todo.completed ? ' is-completed' : ''}`;
        const checkbox = document.createElement('input');
        checkbox.type = 'checkbox';
        checkbox.className = 'todo-checkbox';
        checkbox.id = prefix + todo.id;
        checkbox.checked = todo.completed;
        const label = document.createElement('label');
        label.className = 'todo-label';
        label.htmlFor = checkbox.id;
        label.textContent = todo.content;
        const details = document.createElement('div');
        details.className = 'todo-details';
        details.append(label);
        if (todo.sourceUrl) {
            const link = document.createElement('a');
            link.href = todo.sourceUrl;
            link.textContent = '원문 보기';
            details.append(link);
        }
        if (todo.frequency) {
            const repeat = document.createElement('small');
            repeat.textContent = (todo.frequency === 'DAILY' ? '매일 반복' : '매주 반복') + (todo.repeatActive ? '' : ' · 중단됨');
            details.append(repeat);
        }
        if (todo.dueDate) {
            const time = document.createElement('time');
            time.className = 'todo-time';
            time.dateTime = todo.dueDate;
            time.textContent = todo.startDate ? periodLabel(todo.startDate, todo.dueDate) : `마감 · ${todo.dueDate}`;
            details.append(time);
        }
        if (todo.completed && todo.completedAt) {
            const time = document.createElement('time');
            time.className = 'todo-time';
            time.dateTime = todo.completedAt;
            time.textContent = `완료 · ${new Date(todo.completedAt).toLocaleString('ko-KR')}`;
            details.append(time);
        }
        checkbox.addEventListener('change', function() {
            checkbox.checked = todo.completed;
            mutate(`/api/todo/${todo.id}/completion`, 'PATCH', { completed: !todo.completed },
                    todo.completed ? '미완료 구역으로 옮겼습니다.' : '완료 구역으로 옮겼습니다.', () => {
                        sections.find(section => section.completed !== todo.completed).page = 0;
                    });
        });
        const actions = document.createElement('div');
        actions.className = 'todo-row-actions';
        actions.id = checkbox.id + '-actions';
        actions.hidden = true;
        const toggle = button('⋯', 'todo-more', () => {
            actions.hidden = !actions.hidden;
            toggle.setAttribute('aria-expanded', String(!actions.hidden));
        });
        toggle.setAttribute('aria-label', todo.content + ' 메뉴');
        toggle.setAttribute('aria-controls', actions.id);
        toggle.setAttribute('aria-expanded', 'false');
        row.addEventListener('keydown', event => {
            if (event.key === 'Escape' && !actions.hidden && !event.defaultPrevented) {
                event.preventDefault();
                actions.hidden = true;
                toggle.setAttribute('aria-expanded', 'false');
                toggle.focus();
            }
        });
        actions.append(
                button('수정', 'btn btn-outline-secondary btn-sm', () => edit(row, todo, prefix)),
                button(todo.frequency ? '마감일' : '날짜 · 기간', 'btn btn-outline-secondary btn-sm', () => edit(row, todo, prefix, true)),
                button(todo.frequency ? '회차 삭제' : '삭제', 'btn btn-outline-danger btn-sm', () => {
                    const question = todo.repeatActive ? '이 회차를 삭제할까요? 다음 회차는 예정대로 생성됩니다.' : '이 할 일을 삭제할까요?';
                    if (!isLoading() && !mutating && window.confirm(question)) {
                        mutate(`/api/todo/${todo.id}`, 'DELETE', undefined, '할 일을 삭제했습니다.');
                    }
                })
        );
        if (todo.repeatActive) {
            actions.append(button('반복 중단', 'btn btn-outline-secondary btn-sm', () => {
                if (window.confirm('앞으로의 반복을 중단할까요? 이미 생성된 회차는 보관합니다.')) {
                    mutate(`/api/todo/series/${todo.seriesId}`, 'DELETE', undefined, '반복을 중단했습니다.');
                }
            }));
        }
        if (!todo.completed) {
            actions.append(button('25분 집중','btn btn-outline-primary btn-sm',async()=>{
                try {
                    await Study.api('/focus/target?kind=TODO&id='+todo.id+'&minutes=25','POST');
                    document.getElementById('selectedTask')?.close();
                    location.hash = 'focus';
                } catch(error) {window.alert(error.message);}
            }));
        }
        row.append(checkbox, details, toggle, actions);
        return row;
    }

    function editDates(form, todo) {
        form.classList.add('todo-dates');
        function field(text, control) {
            const label = document.createElement('label');
            const caption = document.createElement('span');
            caption.textContent = text;
            control.className = 'form-control';
            label.append(caption, control);
            form.append(label);
            return {caption, label};
        }
        const mode = document.createElement('select');
        if (!todo.frequency) {
            for (const [value, text] of [['', '하루'], ['RANGE', '여러 날']]) {
                const option = document.createElement('option');
                option.value = value;
                option.textContent = text;
                mode.append(option);
            }
            mode.value = todo.startDate ? 'RANGE' : '';
            field('일정 유형', mode);
        }
        const first = document.createElement('input');
        const last = document.createElement('input');
        for (const input of [first, last]) {
            input.type = 'date';
            input.min = firstDate.min;
            input.max = firstDate.max;
        }
        first.value = todo.startDate || todo.dueDate || '';
        last.value = todo.startDate ? todo.dueDate : '';
        const {caption} = field('', first);
        const {label} = field('종료일', last);
        const sync = () => syncDateFields(mode.value, first, last, caption, label);
        mode.addEventListener('change', sync);
        first.addEventListener('input', sync);
        sync();
        return {first, payload: () => datePayload(first, mode.value === 'RANGE' ? last : null)};
    }

    function edit(row, todo, prefix, editingDate = false) {
        if (isLoading() || mutating) return;
        const editForm = document.createElement('form');
        editForm.className = 'todo-edit-form';
        const dates = editingDate ? editDates(editForm, todo) : null;
        const input = dates ? dates.first : document.createElement('input');
        if (!dates) {
            input.type = 'text';
            input.className = 'form-control';
            input.maxLength = 255;
            input.required = true;
            input.value = todo.content;
            input.setAttribute('aria-label', '할 일 내용 수정');
            editForm.append(input);
        }
        const save = document.createElement('button');
        save.type = 'submit';
        save.className = 'btn btn-primary btn-sm';
        save.textContent = '저장';
        const cancel = () => { if (!mutating) row.replaceWith(createRow(todo, prefix)); };
        editForm.append(save, button('취소', 'btn btn-outline-secondary btn-sm', cancel));
        editForm.addEventListener('submit', function(event) {
            event.preventDefault();
            if (dates) {
                const payload = dates.payload();
                if (payload) mutate(`/api/todo/${todo.id}/due-date`, 'PATCH', payload, '일정을 변경했습니다.');
                return;
            }
            if (!input.value.trim()) {
                showMessage('할 일을 입력해주세요.', true);
                input.focus();
                return;
            }
            mutate(`/api/todo/${todo.id}`, 'PATCH', { content: input.value.trim() }, '할 일을 수정했습니다.');
        });
        editForm.addEventListener('keydown', event => {
            if (event.key === 'Escape') { event.preventDefault(); cancel(); }
        });
        row.replaceChildren(editForm);
        input.focus();
    }

    async function load(section, requestedPage = section.page) {
        if (section.controller) section.controller.abort();
        const requestGeneration = ++section.generation;
        section.controller = new AbortController();
        section.page = requestedPage;
        section.loading = true;
        section.loadFailed = false;
        section.list.replaceChildren();
        section.empty.classList.add('is-hidden');
        section.retry.classList.add('is-hidden');
        section.count.textContent = '불러오는 중…';
        updateControls();
        try {
            const query = new URLSearchParams({page: String(section.page), size: '20', completed: String(section.completed)});
            if (!section.completed && dueFilter.value) query.set('due', dueFilter.value);
            const body = await requestJson(`/api/todo?${query}`, {signal: section.controller.signal});
            if (requestGeneration !== section.generation) return false;
            section.totalPages = body.totalPages;
            if (section.page > 0 && section.page >= section.totalPages) return await load(section, Math.max(0, section.totalPages - 1));
            body.list.forEach(todo => section.list.append(createRow(todo)));
            section.count.textContent = `${body.totalElements}개`;
            section.pageNumber.textContent = `${Math.min(section.page + 1, section.totalPages)} / ${section.totalPages}`;
            section.empty.classList.toggle('is-hidden', body.list.length > 0);
            return true;
        } catch (error) {
            if (requestGeneration !== section.generation || error.name === 'AbortError') return false;
            section.loadFailed = true;
            section.pageNumber.textContent = '—';
            section.count.textContent = '';
            showMessage(error.message || '할 일을 불러오지 못했습니다.', true);
            section.retry.classList.remove('is-hidden');
            return false;
        } finally {
            if (requestGeneration === section.generation) {
                section.loading = false;
                section.controller = null;
                updateControls();
            }
        }
    }

    async function mutate(url, method, payload, successMessage, onSuccess = () => {}) {
        if (isLoading() || mutating) return;
        mutating = true;
        updateControls();
        try {
            const options = { method };
            if (payload !== undefined) {
                options.headers = { 'Content-Type': 'application/json' };
                options.body = JSON.stringify(payload);
            }
            await requestJson(url, options);
            const selection = document.getElementById('selectedTask');
            if (selection?.open) selection.close();
            onSuccess();
            const results = await Promise.all(sections.map(section => load(section)));
            const refreshed = results.every(Boolean);
            showMessage(refreshed ? successMessage : `${successMessage} 목록은 다시 불러와 주세요.`, !refreshed);
        } catch (error) {
            showMessage(error.message || '요청을 처리하지 못했습니다.', true);
        } finally {
            mutating = false;
            updateControls();
        }
    }

    form.addEventListener('submit', function(event) {
        event.preventDefault();
        if (!content.value.trim()) {
            showMessage('할 일을 입력해주세요.', true);
            content.focus();
            return;
        }
        const payload = {content: content.value.trim()};
        if (form.dataset?.boardId) payload.boardId = Number(form.dataset.boardId);
        if (form.dataset?.roomId && form.dataset.messageId) {
            payload.roomId = form.dataset.roomId;
            payload.messageId = form.dataset.messageId;
        }
        const dates = datePayload(firstDate, scheduleType.value === 'RANGE' ? endDate : null);
        if (!dates) return;
        if (dates.dueDate) Object.assign(payload, dates);
        if (scheduleType.value && scheduleType.value !== 'RANGE') {
            if (!dates.dueDate) return showMessage('반복할 첫 마감일을 선택해주세요.', true);
            payload.frequency = scheduleType.value;
        }
        mutate(payload.frequency ? '/api/todo/series' : '/api/todo', 'POST', payload, '할 일을 추가했습니다.', () => {
            if (form.dataset && (payload.boardId || payload.messageId)) {
                delete form.dataset.boardId;
                delete form.dataset.roomId;
                delete form.dataset.messageId;
                document.getElementById('todoSourceHint')?.remove();
            }
            content.value = '';
            firstDate.value = '';
            endDate.value = '';
            scheduleType.value = '';
            schedule.open = false;
            updateSchedule();
            dueFilter.value = '';
            sections[0].page = 0;
        });
    });
    function updateSchedule() {
        const range = scheduleType.value === 'RANGE';
        const repeat = {DAILY:'매일 반복', WEEKLY:'매주 반복'}[scheduleType.value];
        syncDateFields(scheduleType.value, firstDate, endDate,
                document.getElementById('todoDateLabel'), document.getElementById('todoEndField'));
        document.getElementById('todoDueDateHelp').textContent = range
                ? '종료일에 미완료 상태면 사이트 알림을 받습니다.' : '마감일에 미완료 상태면 사이트 알림을 받습니다.';
        if (range) {
            scheduleLabel.textContent = firstDate.value && endDate.value && firstDate.value <= endDate.value
                    ? periodLabel(firstDate.value, endDate.value) : '여러 날';
        } else {
            scheduleLabel.textContent = [firstDate.value && '마감 ' + firstDate.value, repeat].filter(Boolean).join(' · ') || '날짜 · 기간 · 반복 설정';
        }
    }
    updateSchedule();
    for (const date of [firstDate, endDate]) {
        date.addEventListener('input', updateSchedule);
        date.addEventListener('invalid', () => { schedule.open = true; });
    }
    scheduleType.addEventListener('change', updateSchedule);
    dueFilter.addEventListener('change', () => {
        if (!mutating) load(sections[0], 0);
    });
    sections.forEach(section => {
        section.previous.addEventListener('click', () => { if (!section.previous.disabled) load(section, section.page - 1); });
        section.next.addEventListener('click', () => { if (!section.next.disabled) load(section, section.page + 1); });
        section.retry.addEventListener('click', async () => {
            showMessage('');
            await load(section);
        });
    });
    let initialized = false;
    function loadPersonal() {
        if (initialized || root.hidden || mutating) return;
        initialized = true;
        return Promise.all(sections.map(section => load(section)));
    }
    window.addEventListener('hashchange', loadPersonal);
    window.addEventListener('pagehide', () => {
        initialized = false;
        sections.forEach(section => {
            section.generation++;
            section.controller?.abort();
        });
    });
    window.addEventListener('pageshow', event => {
        if (event.persisted) loadPersonal();
    });
    const initial = loadPersonal();
    const task = new URLSearchParams(location.search).get('task');
    if (initial && /^[1-9][0-9]{0,17}$/.test(task)) {
        initial.then(async () => {
            try {
                const {todo} = await requestJson('/api/todo/' + task);
                document.getElementById('selectedTaskRow').replaceChildren(createRow(todo, 'selected-'));
                if (!root.hidden) document.getElementById('selectedTask').showModal();
            } catch (error) {
                showMessage(error.message || '선택한 할 일을 불러오지 못했어요.', true);
            }
        });
    }
});
