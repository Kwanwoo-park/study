import {renderAppeals} from './list.mjs';

export function mountAppealHistory(window, format) {
    const {document, StudyClient, StudyUI: {el}, shortDateTime} = window;
    const refresh = document.getElementById('refreshAppealsButton');
    const appeals = document.getElementById('appealHistory');
    const sanctions = document.getElementById('sanctionList');

    function sanction(item) {
        return el('article', {class: 'report-item'},
            el('strong', {}, format.target(item.targetType) + ' 신고 · ' + format.action(item.sanctionType)),
            el('div', {class: 'report-item-description'}, '신고 사유 · ' + format.reason({reason: item.reportReason})),
            el('div', {class: 'report-item-description'}, '제재 사유 · ' + (item.sanctionReason || '-')),
            el('div', {class: 'report-item-memo'}, '적용일 · ' + shortDateTime(item.startedAt)));
    }

    async function load() {
        if (refresh.disabled) return;
        refresh.disabled = true;
        try {
            const data = await StudyClient.getJson('/api/appeal/context', {cache: 'no-store'});
            renderAppeals(appeals, data.appeals, window);
            sanctions.replaceChildren(...(data.sanctions.length ? data.sanctions.map(sanction) :
                [el('div', {class: 'report-empty'}, '본인에게 적용된 신고·제재 내역이 없습니다.')]));
            refresh.textContent = '새로고침';
        } catch (error) {
            appeals.textContent = error.data?.message || '상소 내역을 불러오지 못했습니다.';
            sanctions.textContent = '신고·제재 내역을 불러오지 못했습니다.';
            refresh.textContent = '다시 시도';
        } finally {
            refresh.disabled = false;
        }
    }

    refresh.addEventListener('click', load);
    return load();
}

if (typeof window !== 'undefined') mountAppealHistory(window, ReportFormat);
