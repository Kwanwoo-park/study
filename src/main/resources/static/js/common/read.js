// Compatibility for classic scripts that use the short, read-only burst retry.
function fetchRead(url) {
    return StudyClient.request(url, {credentials: 'include', retryBurst: true});
}

function readJson(url) {
    return StudyClient.getJson(url, {retryBurst: true});
}
