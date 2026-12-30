import {createCursorList} from '../core/cursor-list.mjs';

// The feed and profile gallery send both the numeric cursor and the last post key.
export function bindBoardPager(container, {list, path, params, render, onEnd}, env = window) {
    return createCursorList({
        list, scrollArea: container, label: '게시글', threshold: 1, onEnd,
        read({nextCursor, before}, signal) {
            const query = new URLSearchParams({...params, cursor: nextCursor - 1});
            if (before) query.set('before', before);
            return env.StudyClient.getJson(path + '?' + query, {retryBurst: true, signal});
        },
        render(data, page) {
            if (!(data.result > 0) || !Array.isArray(data.boards)) throw new Error('게시글 목록 응답을 확인해 주세요.');
            render(data);
            page.before = data.nextBefore;
        },
    }, env).open();
}
