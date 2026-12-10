async function fetchAdminRead(url) {
    const options = {credentials: 'include'};
    const response = await fetch(url, options);
    if (response.status !== 429 || response.headers.get('Retry-After') !== '1') return response;

    await new Promise(resolve => setTimeout(resolve, 1000));
    return fetch(url, options);
}
