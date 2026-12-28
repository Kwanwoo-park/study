package spring.study.common.component;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.core.Authentication;
import org.springframework.web.util.UriUtils;
import spring.study.member.entity.Member;

import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static spring.study.common.component.RateLimit.*;

final class HttpRatePolicy {
    private static final Set<String> WRITE_METHODS = Set.of("POST", "PUT", "PATCH", "DELETE");
    private static final Set<String> SEARCH_PATHS = Set.of("/search", "/board/search", "/member/search", "/api/board/search",
            "/api/member/search", "/api/chat/messages/search", "/api/diary/search",
            "/api/mobile/transfer/recipients");
    private static final Set<String> QUERY_SEARCH_PATHS = Set.of("/api/collection/load", "/api/memos", "/api/member/hub");
    private static final Set<String> MAIL_SEND_PATHS = Set.of("/member/register/verify/send", "/api/mail/confirm",
            "/api/appeal/verification/send", "/api/member/password-verification/send");

    private HttpRatePolicy() {}

    static List<Bucket> buckets(HttpServletRequest request, Authentication authentication, String address) {
        Bucket total = identity(authentication, address);
        String subject = total.subject();
        ArrayList<Bucket> buckets = new ArrayList<>();
        buckets.add(total);
        String path = path(request);
        String method = request.getMethod();
        if (path.startsWith("/login/oauth2/code/") && ("GET".equals(method) || "POST".equals(method))) {
            buckets.add(LOGIN.forSubject(ip(address)));
        }
        if (("PUT".equals(method) || "GET".equals(method)) && path.matches("/api/chat/rooms/[^/]+/files/[0-9a-f-]{36}")) {
            buckets.add(CHAT_CHUNK.forSubject(subject));
        } else if (isRead(request)) {
            if (path.startsWith("/api/")) buckets.add((path.equals("/api/member/logout") ? WRITE : READ).forSubject(subject));
            if (isSearch(request, path)) buckets.add(SEARCH.forSubject(subject));
            if (path.equals("/api/notification/stream")) buckets.add(SSE_CONNECT.forSubject(subject));
        } else if (WRITE_METHODS.contains(method)) {
            addWrites(buckets, request, path, subject, ip(address));
        }
        return buckets;
    }

    static Bucket identity(Principal principal, String address) {
        if (principal instanceof Authentication auth && auth.isAuthenticated() && auth.getPrincipal() instanceof Member user) {
            return MEMBER.forSubject(member(user.getId()));
        }
        return GUEST.forSubject(ip(address));
    }

    private static void addWrites(List<Bucket> buckets, HttpServletRequest request, String path, String subject, String ip) {
        String route = request.getMethod() + " " + path;
        if (path.startsWith("/api/")) {
            // The GET and POST chat preflights perform the same validation.
            buckets.add((route.equals("POST /api/chat/message/check") ? READ : WRITE).forSubject(subject));
        }
        switch (route) {
            case "POST /api/chat/message/share-board", "POST /api/chat/message/outbox" -> buckets.add(WS_MESSAGE.forSubject(subject));
            case "POST /api/board/write" -> buckets.add(POST.forSubject(subject));
            case "POST /api/comment", "POST /api/reply" -> buckets.add(COMMENT.forSubject(subject));
            case "PATCH /api/account/tran", "POST /api/board/purchase", "POST /api/payments/support",
                 "POST /api/payments/pay" -> {
                // Member debits are counted by PaymentApproval after any challenge succeeds.
                if (subject.equals(ip)) buckets.add(TRANSFER.forSubject(subject));
            }
            case "POST /api/payments/splits" -> buckets.add(TRANSFER.forSubject(subject));
            case "POST /api/member/register" -> buckets.add(SIGNUP.forSubject(ip));
        }
        if ("POST".equals(request.getMethod()) && MAIL_SEND_PATHS.contains(path)) buckets.add(SEND_CODE.forSubject(ip));
        String type = request.getContentType();
        if (type != null && type.regionMatches(true, 0, "multipart/", 0, 10)) buckets.add(UPLOAD.forSubject(subject));
    }

    static boolean isRead(HttpServletRequest request) {
        return "GET".equals(request.getMethod()) || "HEAD".equals(request.getMethod());
    }

    private static String path(HttpServletRequest request) {
        String uri = request.getRequestURI().substring(request.getContextPath().length());
        String decoded = UriUtils.decode(uri, StandardCharsets.UTF_8);
        return decoded.endsWith("/") && decoded.length() > 1 ? decoded.substring(0, decoded.length() - 1) : decoded;
    }

    private static boolean isSearch(HttpServletRequest request, String path) {
        if (SEARCH_PATHS.contains(path)) return true;
        if (!QUERY_SEARCH_PATHS.contains(path)) return false;
        String term = request.getParameter("query");
        return term != null && !term.isBlank();
    }
}
