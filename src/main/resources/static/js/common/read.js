// Retry a GET only once, and only for the server’s one-second burst limit.
async function fetchRead(url) {
    const options = {credentials: 'include'};
    const response = await fetch(url, options);
    if (response.status !== 429 || response.headers.get('Retry-After') !== '1') return response;

    await new Promise(resolve => setTimeout(resolve, 1000));
    return fetch(url, options);
}
