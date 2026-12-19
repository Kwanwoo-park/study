package spring.study.common.exception;

/** The member API needs a signed-in user and has no anonymous response. */
public class SessionRequiredException extends RuntimeException {
    public SessionRequiredException() {
        super("유효하지 않은 세션");
    }
}
