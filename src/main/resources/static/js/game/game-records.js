window.createGameRecords = function (games) {
    'use strict';

    const get = id => document.getElementById(id);
    const member = get('games-layout').dataset.member === 'true';
    const entries = get('game-ranking-entries');
    const personal = get('game-ranking-personal');
    const status = get('game-ranking-status');
    const retry = get('game-ranking-retry');
    const weeklyEntries = get('game-weekly-entries');
    const weeklyRank = get('game-weekly-rank');
    let active;
    let csrfRequest;

    function localScore(game) {
        try {
            const value = Number(localStorage.getItem(`study.minigame.${game}.best`));
            if (Number.isFinite(value) && value > 0) return value;
        } catch {
            // Storage can be disabled in the browser.
        }
        return null;
    }

    const records = Object.fromEntries(Object.entries(games).map(([game, rules]) => {
        const best = member ? null : localScore(game);
        const display = get(`${game}-best`);
        display.textContent = best === null ? '—' : rules.format(best);
        return [game, {...rules, display, best, board: null, pending: null, version: 0}];
    }));

    function render(game) {
        if (game !== active) return;
        const record = records[game];
        const board = record.board;
        const renderRows = leaders => (leaders ?? []).map(entry => {
            const row = document.createElement('li');
            for (const value of [`${entry.rank}위`, entry.name, record.format(entry.score)]) {
                const cell = document.createElement('span');
                cell.textContent = value;
                row.append(cell);
            }
            return row;
        });
        const rows = renderRows(board?.leaders);
        entries.replaceChildren(...rows);
        if (weeklyEntries) weeklyEntries.replaceChildren(...renderRows(board?.weekly?.leaders));
        if (weeklyRank) {
            const weekly = board?.weekly;
            const rank = weekly?.personal?.rank;
            const delta = rank && weekly.previousRank != null ? weekly.previousRank - rank : null;
            const movement = delta == null ? '' : delta === 0 ? ' · 지난주와 동일'
                : delta > 0 ? ` · ${delta}계단 상승` : ` · ${-delta}계단 하락`;
            weeklyRank.textContent = rank ? `내 순위 ${rank}위${movement}`
                : weekly ? '이번 주에 등록한 내 기록이 없어요.' : '';
        }

        if (personal) {
            personal.textContent = board?.personal ? `내 순위 ${board.personal.rank}위`
                : board ? '아직 등록한 기록이 없어요.' : '';
        }
        const message = record.saveError || record.loadError
            || (record.saving ? '최고 기록을 저장하고 있어요.' : '')
            || (!board ? '랭킹을 불러오는 중이에요.' : (rows.length ? '' : '아직 등록된 회원 기록이 없어요.'));
        status.textContent = message;
        status.hidden = !message;
        retry.hidden = !record.saveError && !record.loadError;
    }

    function setLeaderboard(game, board) {
        const record = records[game];
        record.board = board;
        if (member) {
            record.best = board.personal?.score ?? null;
            record.display.textContent = record.best === null ? '—' : record.format(record.best);
        }
    }

    async function request(path, options) {
        const response = await fetch(`/api/games/${path}`, {credentials: 'same-origin', ...options});
        if (!response.ok) throw Object.assign(new Error('Game API request failed'), {status: response.status});
        return response.json();
    }

    async function load(game) {
        const record = records[game];
        if (record.saving) return;
        const version = ++record.version;
        record.loadError = '';
        render(game);
        try {
            const board = await request(`${game}/leaderboard`);
            if (version === record.version) setLeaderboard(game, board);
        } catch {
            if (version === record.version) record.loadError = '랭킹을 불러오지 못했어요.';
        }
        render(game);
    }

    async function submit(game, score, retryCsrf = true) {
        csrfRequest ||= request('csrf').catch(error => { csrfRequest = null; throw error; });
        const {headerName, token} = await csrfRequest;
        try {
            return await request(`${game}/record`, {
                method: 'PUT',
                headers: {'Content-Type': 'application/json', [headerName]: token},
                body: JSON.stringify({score})
            });
        } catch (error) {
            if (retryCsrf && error.status === 403) {
                csrfRequest = null;
                return submit(game, score, false);
            }
            throw error;
        }
    }

    async function savePending(game) {
        const record = records[game];
        if (record.saving || record.pending === null) return;
        const score = record.pending;
        record.pending = null;
        if (!improvesRanking(record, score)) {
            record.saveError = '';
            render(game);
            return;
        }

        record.version++;
        record.saving = true;
        record.saveError = record.loadError = '';
        render(game);
        try {
            setLeaderboard(game, await submit(game, score));
        } catch (error) {
            if (record.pending === null || record.better(score, record.pending)) record.pending = score;
            record.saveError = error.status === 401 ? '로그인 상태를 확인해 주세요. 기록 저장을 다시 시도할 수 있어요.'
                : '최고 기록을 저장하지 못했어요.';
        } finally {
            record.saving = false;
            render(game);
        }
        if (!record.saveError) savePending(game);
    }

    function improvesRanking(record, score) {
        if (record.best === null || record.better(score, record.best)) return true;
        const weekly = record.board?.weekly;
        return Boolean(weekly && (!weekly.personal || record.better(score, weekly.personal.score)));
    }

    retry.addEventListener('click', () => {
        if (records[active].pending !== null) savePending(active);
        else load(active);
    });

    return {
        show(game, title) {
            active = game;
            get('game-ranking-name').textContent = title;
            render(game);
            load(game);
        },
        save(game, score) {
            const record = records[game];
            if (!Number.isSafeInteger(score) || score <= 0) return;
            if (member) {
                if (!improvesRanking(record, score)) return;
                if (record.pending === null || record.better(score, record.pending)) record.pending = score;
                savePending(game);
                return;
            }

            const latest = localScore(game);
            if (latest !== null && (record.best === null || record.better(latest, record.best))) record.best = latest;
            if (record.best === null || record.better(score, record.best)) {
                record.best = score;
                try {
                    localStorage.setItem(`study.minigame.${game}.best`, String(score));
                } catch {
                    // Keep the score available for the current page.
                }
            }
            record.display.textContent = record.format(record.best);
        }
    };
};
