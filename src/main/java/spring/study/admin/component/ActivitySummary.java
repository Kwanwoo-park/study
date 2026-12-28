package spring.study.admin.component;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import spring.study.common.time.ServiceTime;
import spring.study.member.entity.Member;

import java.time.LocalDate;
import java.util.*;

@Component
public class ActivitySummary implements HandlerInterceptor, WebMvcConfigurer {
    private static final Set<String> AREAS = Set.of("chat", "board", "todo", "memos", "organizer", "diary",
            "comment", "favorite", "reply", "collection", "playground", "recommendation", "account", "studio");
    private static final Set<String> NON_ACTIVITY_ROUTES = Set.of(
            "/api/studio/maintenance", "/api/studio/token");
    private final TreeMap<LocalDate, Map<String, Set<Long>>> days = new TreeMap<>();

    @Override public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(this).excludePathPatterns("/js/**", "/css/**", "/img/**", "/api/notification/stream");
    }

    @Override public void afterCompletion(HttpServletRequest req, HttpServletResponse res, Object handler, Exception ex) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (ex != null || res.getStatus() >= 300 || auth == null || !(auth.getPrincipal() instanceof Member me)) return;
        String route = String.valueOf(req.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE));
        if (NON_ACTIVITY_ROUTES.contains(route)
                || route.contains("/presence/") || route.contains("/audio/incoming")) return;
        String area = route.replaceFirst("^/(api/)?", "").split("/", 2)[0];
        if (AREAS.contains(area)) visit(ServiceTime.today(), me.getId(), area);
    }

    synchronized void visit(LocalDate day, long member, String area) {
        days.headMap(day.minusDays(13)).clear();
        Map<String, Set<Long>> counts = days.computeIfAbsent(day, ignored -> new TreeMap<>());
        counts.computeIfAbsent("all", ignored -> new HashSet<>()).add(member);
        counts.computeIfAbsent(area, ignored -> new HashSet<>()).add(member);
    }

    public synchronized Set<Long> members(LocalDate date) {
        return Set.copyOf(days.getOrDefault(date, Map.of()).getOrDefault("all", Set.of()));
    }

    public record Day(LocalDate date, int members, int returning, long returnPercent, Map<String, Long> usage) {}

    public synchronized List<Day> snapshot() {
        ArrayList<Day> result = new ArrayList<>();
        for (LocalDate date : days.descendingKeySet()) {
            Map<String, Set<Long>> counts = days.get(date);
            Set<Long> all = counts.get("all");
            Set<Long> yesterday = days.getOrDefault(date.minusDays(1), Map.of()).getOrDefault("all", Set.of());
            int returning = (int) all.stream().filter(yesterday::contains).count();
            TreeMap<String, Long> usage = new TreeMap<>();
            counts.forEach((key, members) -> {
                if (!key.equals("all")) usage.put(key, Math.round(100.0 * members.size() / all.size()));
            });
            result.add(new Day(date, all.size(), returning, yesterday.isEmpty() ? 0 :
                    Math.round(100.0 * returning / yesterday.size()), usage));
        }
        return result;
    }
}
