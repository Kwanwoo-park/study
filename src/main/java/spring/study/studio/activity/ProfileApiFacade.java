package spring.study.studio.activity;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.TypedQuery;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import spring.study.board.entity.Board;
import spring.study.common.entity.CommonVisibility;
import spring.study.studio.project.TemplateLibrary;
import spring.study.common.service.VisibilityAccessPolicy;
import spring.study.common.time.ServiceTime;
import spring.study.member.entity.Member;
import spring.study.studio.Marks;

import java.util.List;
import java.util.Objects;
import java.util.ArrayList;
import java.util.HashSet;

import static spring.study.common.web.RequestChecks.allowed;
import static spring.study.common.web.RequestChecks.found;
import static spring.study.common.web.RequestChecks.require;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ProfileApiFacade {
    private final EntityManager em;
    private final VisibilityAccessPolicy visibility;
    private final ActivityHistory history;
    private final Marks marks;

    public record Edit(String intro, String goal, boolean showActivity, Long boardId, Long projectId,
                       String templateKey, String challengeKey, long revision, boolean includePrivate, boolean includeRoom,
                       List<String> order, List<Pin> extras) {
        public Edit(String intro, String goal, boolean showActivity, Long boardId, Long projectId,
                    String templateKey, String challengeKey, long revision) {
            this(intro,goal,showActivity,boardId,projectId,templateKey,challengeKey,revision,false,false,null,null);
        }
    }
    private static final List<String> SECTIONS = List.of("board","project","template","challenge","achievement","activity");
    public record Pin(String kind, String key) {}
    public record Highlight(String kind, Feature item) {}
    public record Pick(String key, String title) {}
    public record Options(List<Pick> boards, List<Pick> projects, List<Pick> templates, List<Pick> challenges,List<Pick> achievements) {}
    public record Feature(String key, String title, long completed, long total, long price, boolean paused) {
        public Feature(String key, String title, long completed, long total, long price) {
            this(key,title,completed,total,price,false);
        }
    }
    public record Profile(boolean own, String intro, String goal, boolean showActivity, Feature board,
                          Feature project, Feature template, Feature challenge, ActivityHistory.History activity, long revision,
                          boolean includePrivate, boolean includeRoom, List<String> order, List<Highlight> extras, boolean hidden) {}

    public ActivityHistory.History activity(Member me) { return history.read(me, true); }
    public ActivityHistory.History activity(Member me, String type) { return history.read(me,true,true,true,type); }
    public List<ActivityHistory.Event> day(Member me, java.time.LocalDate day, String type) {
        return history.details(me,day,type);
    }

    private StudioProfile profile(Member owner, boolean write) {
        TypedQuery<StudioProfile> query = em.createQuery("from StudioProfile p where p.owner=:owner",
                StudioProfile.class).setParameter("owner", owner);
        if (write) query.setLockMode(LockModeType.PESSIMISTIC_WRITE);
        return query.getSingleResultOrNull();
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

    public Options options(Member me) {
        List<Pick> posts = posts(me,"",0);
        List<Pick> projects = em.createQuery("""
                select cast(p.id as String),p.title from WorkProject p
                where p.owner=:me and p.room is null order by p.id desc
                """, Pick.class).setParameter("me", me).getResultList();
        List<Pick> templates = em.createQuery("""
                select t.shareKey,t.title from PlanTemplate t where t.owner=:me and t.shareKey is not null order by t.id desc
                """, Pick.class).setParameter("me", me).getResultList();
        List<Pick> challenges = em.createQuery("""
                select c.code,c.title from DailyChallenge c where c.owner=:me and c.linkOpen=true
                and c.closed=false and c.ends>=:today order by c.id desc
                """, Pick.class).setParameter("me", me).setParameter("today", ServiceTime.today()).getResultList();
        List<Pick> achievements = em.createQuery("""
                select c.code,c.title from ChallengeParticipant p join p.challenge c
                where p.member=:me and p.active=true and c.linkOpen=true and (c.closed=true or c.ends<:today)
                and exists (select x.id from ChallengeCheck x where x.participant=p) order by c.id desc
                """,Pick.class).setParameter("me",me).setParameter("today",ServiceTime.today()).getResultList();
        return new Options(posts, projects, templates, challenges,achievements);
    }

    private Feature board(Member owner, Member viewer, Long id, boolean follower) {
        if (id == null) return null;
        Board board = em.find(Board.class, id);
        if (board == null || !board.getMember().getId().equals(owner.getId()) || (viewer == null
                ? !follower && board.getVisibility() != CommonVisibility.PUBLIC : !visibility.canPreviewBoard(board, viewer)))
            return null;
        boolean readable = viewer == null ? !board.isPaid() : visibility.canViewBoard(board,viewer);
        String value = readable ? board.getContent() : board.getPreview();
        return new Feature(id.toString(), excerpt(value), 0, 0, board.getPrice());
    }

    private Feature project(Member owner, Long id, boolean own) {
        if (id == null) return null;
        Object[] value = em.createQuery("""
                select p.title, count(i.id),
                    sum(case when t.completed=true then 1 else 0 end)
                from WorkProject p left join ProjectItem i on i.project=p and i.todo is not null
                left join i.todo t
                where p.id=:id and p.owner=:owner and p.room is null group by p.id,p.title
                """, Object[].class).setParameter("id", id).setParameter("owner", owner).getSingleResultOrNull();
        if (value == null) return null;
        return new Feature(own ? id.toString() : "", (String)value[0], (Long)value[2], (Long)value[1], 0);
    }

    private Feature template(Member owner, String key) {
        if (key == null) return null;
        Object[] value = em.createQuery("""
                select t.title,t.price,case when t.price=0 or %s then false else true end
                from PlanTemplate t where t.owner=:owner and t.shareKey=:key
                """.formatted(TemplateLibrary.READY), Object[].class).setParameter("owner", owner).setParameter("key", key).getSingleResultOrNull();
        return value == null ? null : new Feature(key, (String)value[0], 0, 0, (Long)value[1], (Boolean)value[2]);
    }

    private Feature challenge(Member owner, String key) {
        if (key == null) return null;
        String title = em.createQuery("""
                select c.title from DailyChallenge c where c.owner=:owner and c.code=:key and c.linkOpen=true
                and c.closed=false and c.ends>=:today
                """, String.class).setParameter("owner", owner).setParameter("key", key)
                .setParameter("today", ServiceTime.today()).getSingleResultOrNull();
        return title == null ? null : new Feature(key, title, 0, 0, 0);
    }

    private Feature pin(Member owner, Member viewer, Pin pin, boolean own, boolean follower) {
        require(pin != null && pin.key != null && pin.kind != null && pin.key.matches("[0-9a-f-]{1,36}"),"표시할 항목을 확인해 주세요.");
        return switch (pin.kind) {
            case "board", "project" -> {
                require(pin.key.matches("[1-9][0-9]{0,17}"), "잘못된 번호예요.");
                long id = Long.parseLong(pin.key);
                yield pin.kind.equals("board") ? board(owner,viewer,id,follower) : project(owner,id,own);
            }
            case "template" -> template(owner,pin.key);
            case "challenge" -> challenge(owner,pin.key);
            case "achievement" -> {
                Object[] row = em.createQuery("""
                        select c.title,count(x.id) from ChallengeCheck x join x.participant p join p.challenge c
                        where p.member=:owner and p.active=true and c.linkOpen=true and c.code=:key
                        and (c.closed=true or c.ends<:today) group by c.id,c.title
                        """,Object[].class).setParameter("owner",owner).setParameter("key",pin.key)
                        .setParameter("today",ServiceTime.today()).getSingleResultOrNull();
                yield row == null ? null : new Feature(own ? pin.key : "",(String)row[0],(Long)row[1],0,0);
            }
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"잘못된 항목이에요.");
        };
    }

    public Profile view(Member me, Long id) {
        Member owner = id == null ? me : found(em.find(Member.class, id));
        boolean own = me.getId().equals(owner.getId());
        allowed(own || !owner.isAccessBlocked() && visibility.canViewMember(owner, me));
        return render(owner,me,own,false,profile(owner,false));
    }

    public Profile preview(Member me) { return render(me,null,false,false,profile(me,false)); }

    public Profile preview(Member me, Edit input, boolean follower) {
        StudioProfile draft = new StudioProfile();
        apply(me, input, draft);
        return render(me,null,false,follower,draft);
    }

    private Profile render(Member owner, Member viewer, boolean own, boolean follower, StudioProfile p) {
        boolean hidden = viewer == null && (owner.isAccessBlocked() || !follower && owner.getVisibility() != CommonVisibility.PUBLIC);
        if (hidden || p == null)
            return new Profile(own,"","",false,null,null,null,null,null,-1,false,false,SECTIONS,List.of(),hidden);
        ArrayList<Highlight> extras = new ArrayList<>();
        if (p.extraPins != null && !p.extraPins.isBlank()) for (String token : p.extraPins.split(",")) {
            String[] pair = token.split(":");
            Feature value = pin(owner,viewer,new Pin(pair[0],pair[1]),own,follower);
            if (value != null) extras.add(new Highlight(pair[0],value));
        }
        return new Profile(own, p.intro, p.goal, p.showActivity, board(owner, viewer, p.boardId, follower), project(owner, p.projectId, own),
                template(owner, p.templateKey), challenge(owner, p.challengeKey),
                p.showActivity ? history.read(owner,false,p.includePrivate,p.includeRoom,"all") : null, own ? p.revision : -1,
                own && p.includePrivate, own && p.includeRoom,
                p.sectionOrder == null ? SECTIONS : List.of(p.sectionOrder.split(",")),extras,false);
    }

    @Transactional
    public void save(Member me, Edit input) {
        marks.lock(me);
        StudioProfile p = profile(me, true);
        if ((p == null ? -1 : p.revision) != input.revision)
            throw new ResponseStatusException(HttpStatus.CONFLICT, "프로필이 변경됐어요. 다시 열어 주세요.");
        if (p == null) {
            p = new StudioProfile();
            p.owner = me;
        }
        apply(me, input, p);
        if (p.id == null) em.persist(p);
    }

    private void apply(Member me, Edit input, StudioProfile p) {
        p.intro = Objects.requireNonNullElse(input.intro, "").strip();
        p.goal = Objects.requireNonNullElse(input.goal, "").strip();
        require(p.intro.length() <= 200 && p.goal.length() <= 100, "자기소개와 목표 길이를 확인해 주세요.");
        if (input.boardId != null) found(board(me, me, input.boardId, false));
        if (input.projectId != null) found(project(me, input.projectId, true));
        if (input.templateKey != null) found(template(me, input.templateKey));
        if (input.challengeKey != null) found(challenge(me, input.challengeKey));
        if (input.order != null) {
            require(input.order.size()==SECTIONS.size() && input.order.containsAll(SECTIONS),"프로필 순서를 확인해 주세요.");
            p.sectionOrder = String.join(",",input.order);
        }
        if (input.extras != null) {
            require(input.extras.size() <= 11, "종류별로 3개까지 선택할 수 있어요.");
            HashSet<Pin> selected = new HashSet<>(List.of(new Pin("board",String.valueOf(input.boardId)),
                    new Pin("project",String.valueOf(input.projectId)),new Pin("challenge",input.challengeKey),
                    new Pin("template",input.templateKey)));
            ArrayList<String> keys = new ArrayList<>();
            for (Pin x : input.extras) {
                found(pin(me,me,x,true,false));
                require(selected.add(x) && selected.stream().filter(s -> x.kind.equals(s.kind)).count() <= 3,
                        "중복 없이 종류별로 3개까지 선택해 주세요.");
                keys.add(x.kind+":"+x.key);
            }
            p.extraPins = String.join(",",keys);
        }
        p.includePrivate = input.showActivity && input.includePrivate;
        p.includeRoom = input.showActivity && input.includeRoom;
        p.showActivity = input.showActivity;
        p.boardId = input.boardId;
        p.projectId = input.projectId;
        p.templateKey = input.templateKey;
        p.challengeKey = input.challengeKey;
    }
}
