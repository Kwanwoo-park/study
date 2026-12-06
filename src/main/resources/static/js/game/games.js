(function () {
    'use strict';

    const get = id => document.getElementById(id);
    const choices = document.querySelectorAll('[data-game]');
    const points = value => `${value}점`;
    const level = value => `${value}단계`;
    const seconds = value => `${(value / 1000).toFixed(1)}초`;
    const preciseSeconds = value => `${(value / 1000).toFixed(3)}초`;
    const records = window.createGameRecords({
        symbols: {format: points, better: (score, best) => score > best},
        sequence: {format: level, better: (score, best) => score > best},
        pairs: {format: preciseSeconds, better: (score, best) => score < best}
    });

    function shuffle(items) {
        for (let i = items.length - 1; i > 0; i--) {
            const j = Math.floor(Math.random() * (i + 1));
            [items[i], items[j]] = [items[j], items[i]];
        }
        return items;
    }

    function buildBoard(id, count, onSelect) {
        const board = get(id);
        return Array.from({length: count}, (_, index) => {
            const tile = document.createElement('button');
            tile.type = 'button';
            tile.className = 'game-tile';
            tile.addEventListener('click', () => onSelect(tile, index));
            board.append(tile);
            return tile;
        });
    }

    function symbolGame() {
        const symbols = [
            {mark: '◆', name: '마름모'}, {mark: '●', name: '원'}, {mark: '▲', name: '삼각형'},
            {mark: '■', name: '정사각형'}, {mark: '✚', name: '십자'}, {mark: '★', name: '별'}
        ];
        const target = get('symbols-target');
        const mark = get('symbols-target-mark');
        const timer = get('symbols-time');
        const scoreDisplay = get('symbols-score');
        const status = get('symbols-status');
        const start = get('symbols-start');
        const tiles = buildBoard('symbols-board', 9, selectTile);
        let deadline = 0;
        let timerId;
        let score = 0;
        let targetTile = -1;

        function showTarget() {
            const symbol = symbols[Math.floor(Math.random() * symbols.length)];
            const distractors = symbols.filter(item => item !== symbol);
            const spots = tiles.map((_, index) => index).filter(index => index !== targetTile);
            targetTile = spots[Math.floor(Math.random() * spots.length)];
            mark.textContent = symbol.mark;
            target.setAttribute('aria-label', `목표 기호 ${symbol.name}`);
            tiles.forEach((tile, index) => {
                const item = index === targetTile ? symbol : distractors[Math.floor(Math.random() * distractors.length)];
                tile.textContent = item.mark;
                tile.setAttribute('aria-label', item.name);
            });
            return symbol.name;
        }

        function selectTile(_, index) {
            if (!deadline || updateClock() === 0) return;
            if (index === targetTile) {
                scoreDisplay.textContent = points(++score);
                status.textContent = `다음 목표: ${showTarget()}`;
                return;
            }
            deadline -= 2000;
            status.textContent = '다른 기호예요. 2초가 줄었어요.';
            updateClock();
        }

        function stopClock() {
            clearInterval(timerId);
            deadline = 0;
            tiles.forEach(tile => { tile.disabled = true; });
        }

        function updateClock() {
            const remaining = Math.max(0, Math.ceil((deadline - performance.now()) / 1000));
            timer.textContent = `${remaining}초`;
            if (remaining === 0) {
                stopClock();
                records.save('symbols', score);
                status.textContent = `시간 종료! ${points(score)}를 얻었어요.`;
                start.textContent = '다시 하기';
            }
            return remaining;
        }

        function reset() {
            stopClock();
            score = 0;
            targetTile = -1;
            mark.textContent = '—';
            target.removeAttribute('aria-label');
            tiles.forEach(tile => {
                tile.textContent = '·';
                tile.setAttribute('aria-label', '빈 칸');
            });
            scoreDisplay.textContent = points(score);
            timer.textContent = '20초';
            start.textContent = '시작하기';
            status.textContent = '';
        }

        start.addEventListener('click', () => {
            reset();
            status.textContent = `목표 기호: ${showTarget()}`;
            deadline = performance.now() + 20000;
            timerId = setInterval(updateClock, 100);
            tiles.forEach(tile => { tile.disabled = false; });
            start.textContent = '다시 시작';
            tiles[0].focus();
        });
        reset();
        return reset;
    }

    function sequenceGame() {
        const pads = Array.from(get('sequence-board').querySelectorAll('[data-pad]'));
        const levelDisplay = get('sequence-level');
        const status = get('sequence-status');
        const start = get('sequence-start');
        let pattern = [];
        let position = 0;
        let accepting = false;
        let playback;

        function setInput(enabled) {
            accepting = enabled;
            pads.forEach(pad => pad.setAttribute('aria-disabled', String(!enabled)));
        }

        function reset() {
            clearTimeout(playback);
            pads.forEach(pad => { delete pad.dataset.lit; });
            setInput(false);
            pattern = [];
            levelDisplay.textContent = level(1);
            status.textContent = '';
            start.textContent = '시작하기';
        }

        function playPattern(index) {
            if (index === pattern.length) {
                status.textContent = '이제 기억한 순서대로 눌러요.';
                setInput(true);
                return;
            }
            const pad = pads[pattern[index]];
            status.textContent = `${index + 1}번째 불빛: ${pad.getAttribute('aria-label')}`;
            pad.dataset.lit = 'true';
            playback = setTimeout(() => {
                delete pad.dataset.lit;
                playback = setTimeout(() => playPattern(index + 1), 240);
            }, 680);
        }

        function nextLevel() {
            setInput(false);
            pattern.push(Math.floor(Math.random() * pads.length));
            position = 0;
            levelDisplay.textContent = level(pattern.length);
            status.textContent = '빛나는 칸을 기억하세요.';
            playback = setTimeout(() => playPattern(0), 700);
        }

        pads.forEach((pad, index) => pad.addEventListener('click', () => {
            if (!accepting) return;
            if (index !== pattern[position]) {
                setInput(false);
                status.textContent = `${level(pattern.length)}에서 순서가 달랐어요. 다시 도전해 보세요.`;
                start.textContent = '다시 하기';
                return;
            }
            position++;
            if (position === pattern.length) {
                records.save('sequence', pattern.length);
                nextLevel();
            } else {
                status.textContent = `${position}개 맞았어요. 다음 칸을 눌러요.`;
            }
        }));

        start.addEventListener('click', () => {
            reset();
            nextLevel();
            start.textContent = '다시 시작';
            pads[0].focus();
        });
        return reset;
    }

    function pairsGame() {
        const timer = get('pairs-time');
        const count = get('pairs-count');
        const status = get('pairs-status');
        const start = get('pairs-start');
        const tiles = buildBoard('pairs-board', 16, selectTile);
        let selected = null;
        let remaining = 8;
        let startedAt;
        let timerId;
        let clearMiss;

        function clearSelection(tile) {
            tile.setAttribute('aria-pressed', 'false');
        }

        function reset() {
            clearInterval(timerId);
            clearTimeout(clearMiss);
            clearMiss = undefined;
            selected = null;
            remaining = 8;
            tiles.forEach(tile => {
                tile.textContent = '·';
                tile.disabled = true;
                tile.setAttribute('aria-label', '빈 칸');
                clearSelection(tile);
                delete tile.dataset.matched;
                delete tile.dataset.miss;
            });
            count.textContent = '8쌍';
            timer.textContent = seconds(0);
            status.textContent = '';
            start.textContent = '시작하기';
        }

        function selectTile(tile) {
            if (clearMiss || tile.disabled) return;
            if (selected === tile) {
                clearSelection(tile);
                selected = null;
                status.textContent = '';
                return;
            }
            if (!selected) {
                selected = tile;
                tile.setAttribute('aria-pressed', 'true');
                status.textContent = `${tile.textContent}을 선택했어요. 두 번째 숫자를 골라요.`;
                return;
            }

            const first = selected;
            selected = null;
            clearSelection(first);
            if (Number(first.textContent) + Number(tile.textContent) !== 10) {
                status.textContent = '합이 10이 아니에요. 다른 짝을 골라요.';
                first.dataset.miss = tile.dataset.miss = 'true';
                clearMiss = setTimeout(() => {
                    delete first.dataset.miss;
                    delete tile.dataset.miss;
                    clearMiss = undefined;
                }, 350);
                return;
            }

            for (const match of [first, tile]) {
                match.dataset.matched = 'true';
                match.disabled = true;
                match.setAttribute('aria-label', '맞춘 칸');
            }
            count.textContent = `${--remaining}쌍`;
            if (remaining) {
                status.textContent = '한 쌍을 맞췄어요.';
                tiles.find(item => !item.disabled).focus();
                return;
            }

            const elapsed = performance.now() - startedAt;
            clearInterval(timerId);
            timer.textContent = seconds(elapsed);
            records.save('pairs', Math.max(1, Math.round(elapsed)));
            status.textContent = `${seconds(elapsed)} 만에 모두 맞췄어요!`;
            start.textContent = '다시 하기';
            start.focus();
        }

        start.addEventListener('click', () => {
            reset();
            const numbers = shuffle(Array.from({length: remaining}, () => {
                const number = Math.floor(Math.random() * 9) + 1;
                return [number, 10 - number];
            }).flat());
            tiles.forEach((tile, index) => {
                tile.textContent = String(numbers[index]);
                tile.removeAttribute('aria-label');
                tile.disabled = false;
            });
            startedAt = performance.now();
            timerId = setInterval(() => { timer.textContent = seconds(performance.now() - startedAt); }, 100);
            start.textContent = '다시 시작';
            tiles[0].focus();
        });
        reset();
        return reset;
    }

    const resetGame = {symbols: symbolGame(), sequence: sequenceGame(), pairs: pairsGame()};
    let active = 'symbols';
    records.show(active, choices[0].querySelector('strong').textContent);

    choices.forEach(choice => choice.addEventListener('click', () => {
        const game = choice.dataset.game;
        if (game === active) return;
        resetGame[active]();
        active = game;
        records.show(active, choice.querySelector('strong').textContent);
        choices.forEach(option => {
            const selected = option === choice;
            option.setAttribute('aria-pressed', String(selected));
            get(option.getAttribute('aria-controls')).hidden = !selected;
        });
    }));
})();
