package spring.study.payment;

import java.util.List;
import java.util.Map;

import static spring.study.common.web.RequestChecks.require;

/** Both histories read one extra row to detect the next page without a count query. */
final class PaymentPage {
    private static final int SIZE = 20;
    static final int FETCH_SIZE = SIZE + 1;

    private PaymentPage() {}

    static int offset(int page) {
        require(page >= 0 && page < Integer.MAX_VALUE / SIZE, "페이지 번호를 확인해 주세요.");
        return page * SIZE;
    }

    static Map<String, Object> fields(List<?> items) {
        return Map.of("items", items.subList(0, Math.min(items.size(), SIZE)), "more", items.size() > SIZE);
    }
}
