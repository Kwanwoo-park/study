package spring.study.common.exception;

import org.springframework.dao.DataAccessException;

public class RateLimitUnavailable extends DataAccessException {
    public RateLimitUnavailable(Throwable cause) {
        super("요청 한도를 확인할 수 없습니다. 잠시 후 다시 시도해 주세요.", cause);
    }
}
