const ReportFormat = (() => {
    const targets = {MEMBER: '회원', BOARD: '게시글', TEMPLATE: '템플릿', COMMENT: '댓글', CHAT_MESSAGE: '채팅 메시지', FORBIDDEN_WORD: '금칙어 신청'};
    const statuses = {
        PENDING: '접수 대기', REVIEWING: '검토 중', RESOLVED: '처리 완료', REJECTED: '반려', CANCELED: '취소됨'
    };
    const actions = {
        NONE: '없음', CONTENT_DELETE: '콘텐츠 삭제', WARNING: '경고',
        TEMPORARY_SUSPEND: '임시 정지', PERMANENT_BAN: '영구 정지', REGISTER_WORD: '금칙어 등록'
    };
    const reasons = {
        SPAM: '스팸/도배', ABUSE: '욕설/괴롭힘', HATE: '혐오 표현', SEXUAL: '성적인 콘텐츠',
        FRAUD: '사기/허위 정보', PERSONAL_INFO: '개인정보 노출', COPYRIGHT: '저작권 침해', ETC: '기타'
    };

    function label(labels, value) {
        return Object.hasOwn(labels, value) ? labels[value] : value || '-';
    }

    return {
        targetLabel: type => type === 'FORBIDDEN_WORD' ? '신청 단어' : '대상 ID',
        target: value => label(targets, value),
        status: value => label(statuses, value),
        action: value => label(actions, value),
        reason({reason, reasonDetail}) {
            const text = label(reasons, reason);
            return reason === 'ETC' && reasonDetail ? text + ': ' + reasonDetail : text;
        },
        historyReason({reason, reasonDetail}) {
            const text = label(reasons, reason);
            return reasonDetail ? text + ' - ' + reasonDetail : text;
        }
    };
})();
