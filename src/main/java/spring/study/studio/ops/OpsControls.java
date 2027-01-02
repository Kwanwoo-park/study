package spring.study.studio.ops;

import jakarta.servlet.http.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.*;
import org.springframework.web.servlet.config.annotation.*;
import spring.study.member.entity.*;
import java.util.*;
import static spring.study.common.web.RequestChecks.require;

@Component
@RequiredArgsConstructor
@Slf4j
public class OpsControls implements HandlerInterceptor, WebMvcConfigurer {
    private final OpsStore store;
    private final Maintenance maintenance;
    private static final Map<String,List<String>> GROUPS=Map.of(
            "cinema",List.of("/roof/cinema"),
            "club",List.of("/roof"),
            "videos",List.of("/videos","/playlists","/comments","/video-notes"),
            "groups",List.of("/rooms","/pins","/tasks","/saved"),
            "sharing",List.of("/notes"));
    private final Map<String,Boolean> enabled=new java.util.concurrent.ConcurrentHashMap<>();

    @EventListener(ApplicationReadyEvent.class)
    public void init() {
        GROUPS.keySet().forEach(k->enabled.put(k,true));
        store.list("flag",100).forEach(e->enabled.put(e.label(),e.amount()==1));
    }

    public Map<String,Boolean> flags() { return Map.copyOf(enabled); }
    public synchronized void toggle(String name,boolean value) {
        require(GROUPS.containsKey(name),"지원하지 않는 기능입니다.");
        store.flag(name,value);
        enabled.put(name,value);
    }

    @Override public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(this).excludePathPatterns("/js/**","/css/**","/img/**");
    }

    @Override public boolean preHandle(HttpServletRequest req,HttpServletResponse res,Object handler) throws java.io.IOException {
        String route=String.valueOf(req.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE));
        if (!Set.of("GET","HEAD","OPTIONS").contains(req.getMethod()) && !route.contains("logout")
                && maintenance.current().active()) {
            Authentication login = SecurityContextHolder.getContext().getAuthentication();
            if (login!=null && login.getPrincipal() instanceof Member m && m.getRole()!=Role.ADMIN) {
                res.setStatus(503);
                res.setContentType("application/json;charset=UTF-8");
                res.getWriter().write("{\"message\":\"점검 중입니다. 종료 후 다시 시도해 주세요.\"}");
                return false;
            }
        }
        if(!route.startsWith("/api/studio/")) return true;
        res.setHeader("Cache-Control","no-store");
        for (Map.Entry<String, List<String>> group : GROUPS.entrySet()) {
            if(enabled.getOrDefault(group.getKey(),true)) continue;
            for (String prefix : group.getValue()) {
                if(!route.startsWith("/api/studio"+prefix)) continue;
                spring.study.common.component.BusinessResponse.CONFLICT.expected(res);
                res.setStatus(409);
                res.setContentType("application/json;charset=UTF-8");
                res.getWriter().write("{\"message\":\"관리자가 이 기능을 잠시 중지했어요.\"}");
                return false;
            }
        }
        return true;
    }

    static boolean isAuditName(String name) {
        return GROUPS.containsKey(name) || JobMonitor.MANUAL.contains(name);
    }

    @Override public void afterCompletion(HttpServletRequest req,HttpServletResponse res,Object handler,Exception ex) {
        if(Set.of("GET","HEAD","OPTIONS").contains(req.getMethod())) return;
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if(auth==null || !(auth.getPrincipal() instanceof Member member) || member.getRole()!=Role.ADMIN) return;
        String route=String.valueOf(req.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE));
        if(!(route.startsWith("/admin/") || route.startsWith("/api/admin/") || route.startsWith("/api/studio/admin/")
                || route.endsWith("/delete") || route.endsWith("/block") || route.endsWith("/role"))) return;
        // Record route templates and numeric identifiers only. Never keep a body, email or IP.
        StringBuilder label=new StringBuilder(req.getMethod()+" "+route);
        if(req.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE) instanceof Map<?,?> ids) {
            ids.forEach((key,value)->{
                String v=String.valueOf(value);
                if(v.matches("[0-9]{1,18}") || ("name".equals(key) && isAuditName(v))) label.append(" ").append(key).append("=").append(v);
            });
        }
        if (route.equals("/api/studio/admin/flags/{name}")) {
            label.append(" enabled=").append(Boolean.parseBoolean(req.getParameter("enabled")));
        }
        try { store.audit(member.getId(),label.toString(),ex==null?res.getStatus():500); }
        catch(RuntimeException failure) { log.warn("관리 작업 기록 실패 {}",route); }
    }
}
