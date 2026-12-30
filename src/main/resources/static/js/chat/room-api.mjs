const toolErrors = {
    404: '파일 또는 채팅방을 찾을 수 없어요.',
    409: '다른 기기에서 변경했어요. 새로고침해 주세요.',
    413: '보관 용량을 초과했어요.',
    415: '지원하지 않는 파일 형식입니다.',
    429: '잠시 후 다시 시도해 주세요.',
};

function toolError(status, data) {
    return new Error(data?.message || toolErrors[status] || '요청을 처리할 수 없어요.');
}

export function createRoomApi(window) {
    const {document, StudyClient} = window;
    const room = document.getElementById('room').value;
    const base = '/api/chat/rooms/' + encodeURIComponent(room);
    const wait = ms => new Promise(resolve => window.setTimeout(resolve, ms));
    const toolOptions = {cache: 'no-store', redirect: 'error'};

    function json(path, options, fallback) {
        return StudyClient.json(base + path, {cache: 'no-store', credentials: 'include', ...options}, {fallback});
    }

    async function read(path, signal) {
        try {
            const value = await json(path, {signal, retryBurst: path === '/details'}, '불러오지 못했습니다. 새로고침으로 다시 시도해 주세요.');
            if (!value) throw new Error('서버 응답을 확인할 수 없습니다. 다시 시도해 주세요.');
            return value;
        } catch (error) {
            if (error.status === 401) error.message = '로그인이 필요합니다. 다시 로그인해 주세요.';
            if (error.status === 403) error.message = '참여 중인 채팅방만 조회할 수 있습니다.';
            throw error;
        }
    }

    async function tool(path, method = 'GET', jsonBody) {
        try {
            return await StudyClient.json(base + path, {...toolOptions, method, jsonBody});
        } catch (error) {
            if (error.status) throw toolError(error.status, error.data);
            throw error;
        }
    }

    // Only file chunks can be replayed at the same offset. Drafts and votes are never retried.
    async function fileChunk(id, offset, part) {
        const path = base + '/files/' + encodeURIComponent(id) + '?offset=' + offset;
        const options = part ? {method: 'PUT', headers: {'Content-Type': 'application/octet-stream'}, body: part}
            : {method: 'GET'};
        if (offset > 0) await wait(100);
        for (let attempt = 0; ; attempt++) {
            const response = await StudyClient.request(path, {...toolOptions, ...options});
            if (response.status === 429 && attempt < 2) {
                const seconds = Number(response.headers.get('Retry-After')) || 1;
                if (seconds > 0 && seconds <= 10) {
                    await wait(seconds * 1000);
                    continue;
                }
            }
            if (!response.ok) throw toolError(response.status, await response.json().catch(() => null));
            if (part) return response.json();
            if (!response.headers.get('content-type')?.includes('application/octet-stream')) {
                throw new Error('파일을 다시 확인해 주세요.');
            }
            return response.blob();
        }
    }

    return {
        room, read, tool, fileChunk,
        polls: (path, options) => json('/polls' + path, options, '투표를 처리하지 못했습니다.'),
        sync: cursor => StudyClient.getJson('/api/chat/sync' + (cursor == null ? '' : '?cursor=' + cursor), toolOptions),
    };
}
