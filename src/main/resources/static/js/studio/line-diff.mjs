const SAME = 0;
const REMOVED = -1;
const ADDED = 1;
const MAX_CELLS = 250_000;

// Longest common subsequence lengths, limited to the changed part of the document.
function matchLengths(before, after) {
    const width = after.length + 1;
    const size = (before.length + 1) * width;
    if (size > MAX_CELLS) return null;

    const cells = new Uint16Array(size);
    const at = (row, column) => cells[row * width + column];
    for (let row = before.length - 1; row >= 0; row--) {
        for (let column = after.length - 1; column >= 0; column--) {
            cells[row * width + column] = before[row] === after[column]
                ? 1 + at(row + 1, column + 1)
                : Math.max(at(row + 1, column), at(row, column + 1));
        }
    }
    return at;
}

function compareMiddle(before, after, emit, merged) {
    const matches = matchLengths(before, after);
    let row = 0;
    let column = 0;
    const sameLine = () => row < before.length && column < after.length && before[row] === after[column];

    while (row < before.length || column < after.length) {
        const start = row;
        const otherStart = column;
        if (sameLine()) {
            while (sameLine()) {
                row++;
                column++;
            }
            emit(SAME, before.slice(start, row));
            continue;
        }

        // Prefer deletions on ties and when the document is too large for the matrix.
        while ((row < before.length || column < after.length) && !sameLine()) {
            if (column === after.length) row++;
            else if (row === before.length) column++;
            else if (!matches || matches(row + 1, column) >= matches(row, column + 1)) row++;
            else column++;
        }
        emit(REMOVED, before.slice(start, row));
        if (row > start && column > otherStart) merged.push('');
        emit(ADDED, after.slice(otherStart, column));
    }
}

export function compareLines(first, second) {
    const before = first ? first.split('\n') : [];
    const after = second ? second.split('\n') : [];
    const parts = [];
    const merged = [];
    function emit(kind, lines) {
        if (!lines.length) return;
        parts.push({kind, text: lines.join('\n')});
        merged.push(...lines);
    }

    let start = 0;
    let beforeEnd = before.length;
    let afterEnd = after.length;
    while (start < beforeEnd && start < afterEnd && before[start] === after[start]) start++;
    while (beforeEnd > start && afterEnd > start && before[beforeEnd - 1] === after[afterEnd - 1]) {
        beforeEnd--;
        afterEnd--;
    }

    emit(SAME, before.slice(0, start));
    compareMiddle(before.slice(start, beforeEnd), after.slice(start, afterEnd), emit, merged);
    emit(SAME, before.slice(beforeEnd));
    return {parts, merged: merged.join('\n')};
}
