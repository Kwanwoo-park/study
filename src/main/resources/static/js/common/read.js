// Retry a GET only once, and only for the server’s one-second burst limit.
async function fetchRead(url) {
    const options = {credentials: 'include'};
    const response = await fetch(url, options);
    if (response.status !== 429 || response.headers.get('Retry-After') !== '1') return response;

    await new Promise(resolve => setTimeout(resolve, 1000));
    return fetch(url, options);
}

// Only safe, read-only requests may use this helper. Never replay a form submission.
async function readJson(url) {
    const response = await fetchRead(url);
    if (!response.ok) throw new Error('조회 실패 (' + response.status + ')');
    const data = await response.json();
    if (data?.result < 0) throw new Error(data.message || '조회 실패');
    return data;
}
