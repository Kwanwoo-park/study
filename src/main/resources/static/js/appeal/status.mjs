const names = {PENDING: '검토 대기', REVIEWING: '검토 중', ACCEPTED: '승인', REJECTED: '반려'};

export function appealStatus(status) {
    return Object.hasOwn(names, status) ? names[status] : status || '-';
}
