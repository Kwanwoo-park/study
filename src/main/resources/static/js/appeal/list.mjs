import {appealStatus} from './status.mjs';

// Both verified guests and signed-in members can read their own appeals.
export function renderAppeals(list, appeals, {StudyUI: {el}, shortDateTime}) {
    if (!appeals.length) {
        list.replaceChildren(el('div', {class: 'report-empty'}, '작성한 상소문이 없습니다.'));
        return;
    }
    list.replaceChildren(...appeals.map(item =>
        el('details', {class: 'report-item appeal-history-item'},
            el('summary', {}, el('strong', {}, item.title), ' · ', appealStatus(item.status),
                el('span', {}, '접수일 · ' + shortDateTime(item.registerTime))),
            el('p', {class: 'appeal-history-content'}, item.content))));
}
