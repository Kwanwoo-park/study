package spring.study.studio.activity;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import spring.study.board.entity.Board;
import spring.study.common.service.VisibilityAccessPolicy;
import spring.study.common.time.ServiceTime;
import spring.study.member.entity.Member;
import spring.study.studio.Marks;

import java.util.List;
import java.util.Objects;
import java.util.ArrayList;
import java.util.HashSet;

import static spring.study.studio.Checks.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ProfileFacade {
    private final EntityManager em;
    private final VisibilityAccessPolicy visibility;
    private final ActivityHistory history;
    private final Marks marks;

    public record Pick(String key, String title) {}
    public ActivityHistory.History activity(Member me) { return history.read(me, true); }
    public ActivityHistory.History activity(Member me, String type) { return history.read(me,true,true,true,type); }
    public List<ActivityHistory.Event> day(Member me, java.time.LocalDate day, String type) {
        return history.details(me,day,type);
    }

    private String excerpt(String content) {
        if (content == null || content.isBlank()) return "게시글";
        return content.lines().findFirst().orElse("게시글").strip().replaceFirst("(?s)^(.{70}).+$", "$1…");
    }

    public List<Pick> posts(Member me, String q, int page) {
        require(q.length() <= 80 && page >= 0 && page < 10000, "검색 범위를 확인해 주세요.");
        return em.createQuery("""
                select b.id, b.content from board b where b.member=:me
                and (:q='' or locate(lower(:q),lower(b.content))>0) order by b.id desc
                """,Object[].class).setParameter("q",q.strip()).setParameter("me", me)
                .setFirstResult(50*page).setMaxResults(50).getResultList().stream()
                .map(r -> new Pick(r[0].toString(), excerpt((String)r[1]))).toList();
    }
}
