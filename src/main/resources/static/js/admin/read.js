async function fetchAdminRead(url) {
    const options = {credentials: 'include'};
    const response = await fetch(url, options);
    if (response.status !== 429 || response.headers.get('Retry-After') !== '1') return response;

    await new Promise(resolve => setTimeout(resolve, 1000));
    return fetch(url, options);
}

function formatDateTime(value) {
    if (!value) return '-';

    const date = new Date(value);

    if (Number.isNaN(date.getTime())) {
        return value;
    }

    return date.toLocaleString('ko-KR');
}
