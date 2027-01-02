package spring.study.studio.project;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import spring.study.common.time.ServiceTime;
import spring.study.member.entity.Member;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static spring.study.common.web.RequestChecks.allowed;
import static spring.study.common.web.RequestChecks.found;
import static spring.study.common.web.RequestChecks.require;
import static spring.study.common.web.RequestChecks.text;

@Service
@Transactional
@RequiredArgsConstructor
public class TemplateLibrary {
    private final EntityManager em;

    public static final String READY = """
            (t.paused=false and exists (select a.account from account a where a.account=t.payoutAccount
             and a.member=t.owner and a.accountStatus=spring.study.account.entity.AccountStatus.ACTIVE
             and a.accountType=spring.study.account.entity.AccountType.DEPOSIT_WITHDRAWAL))
            """;
    private static final String RESTRICTED = """
            exists (select r.id from report r where r.targetType=spring.study.report.entity.ReportTargetType.TEMPLATE
                and r.status=spring.study.report.entity.ReportStatus.RESOLVED
                and r.action=spring.study.report.entity.ReportAction.CONTENT_DELETE
                and r.targetId=concat(cast(t.id as String),':',t.versionKey))
            """;

    static void checkPublication(EntityManager em, PlanTemplate t) {
        if (t.versionKey == null) return;
        Long blocked = em.createQuery("select t.id from PlanTemplate t where t.id=:id and "+RESTRICTED,Long.class)
                .setParameter("id",t.id).getSingleResultOrNull();
        require(blocked == null, "관리자가 공유를 종료한 버전이에요. 본문을 수정해 주세요.");
    }

    public record Summary(long id, String title, String shareKey, long revision, long price,
                          boolean paused, boolean starred, String tags, long copies, boolean restricted) {}
    public record Settings(boolean starred, String tags, long revision) {}
    public record Snapshot(long id, String title, java.time.LocalDateTime savedAt) {}
    public record Document(String title, String body, long revision) {}
    public record Share(boolean shared, long revision) {}

    @Transactional(readOnly = true)
    public List<Summary> list(Member me) {
        return em.createQuery("select t.id, t.title, t.shareKey, t.revision, t.price, case when t.price=0 or "
                + READY + " then false else true end, t.starred, t.tags, t.copies, "
                + RESTRICTED + " from PlanTemplate t "
                + "where t.owner=:me order by t.starred desc, t.id desc", Summary.class).setParameter("me", me).getResultList();
    }

    private PlanTemplate own(Member me, long id, LockModeType mode) {
        PlanTemplate t = found(em.find(PlanTemplate.class, id, mode));
        allowed(t.owner.getId().equals(me.getId()));
        return t;
    }

    public Document own(Member me, long id) {
        return document(own(me, id, LockModeType.PESSIMISTIC_READ));
    }

    public record Offer(String title, String body, long revision, String preview, long price,
                        String seller, boolean locked, boolean purchased, boolean paused, int tasks,
                        long days, int noteLines, long sourceId, boolean refunded) {}

    public Offer offer(Member viewer, UUID key) {
        return offer(viewer,key,LockModeType.PESSIMISTIC_READ);
    }

    Offer offerForCopy(Member viewer, UUID key) {
        Offer offer = offer(viewer,key,LockModeType.PESSIMISTIC_WRITE);
        allowed(!offer.locked);
        return offer;
    }

    private Offer offer(Member viewer, UUID key, LockModeType lock) {
        TemplatePurchase purchased = receipt(viewer, key.toString(), false);
        if (purchased != null && purchased.refundId == null) return copy(purchased);
        PlanTemplate t = found(em.createQuery("from PlanTemplate t where t.shareKey=:key", PlanTemplate.class)
                .setParameter("key", key.toString()).setLockMode(lock).getSingleResultOrNull());
        boolean own = t.owner.getId().equals(viewer.getId());
        if (!own && t.price > 0 && t.versionKey != null && purchased == null) {
            purchased = receipt(viewer, t.versionKey, true);
            if (purchased != null && purchased.refundId == null) return copy(purchased);
        }
        allowed(own || !t.owner.isAccessBlocked());
        boolean locked = !own && t.price > 0;
        boolean paused = locked && em.createQuery("select t.id from PlanTemplate t where t.id=:id and " + READY, Long.class)
                .setParameter("id", t.id).getResultList().isEmpty();
        LocalDate start = ServiceTime.today();
        TemplatePlan plan = TemplatePlan.read(t.body, start);
        long days = plan.steps().stream().map(TemplatePlan.Step::due).filter(java.util.Objects::nonNull)
                .mapToLong(date -> Math.max(0, java.time.temporal.ChronoUnit.DAYS.between(start, date) + 1)).max().orElse(0);
        return new Offer(t.title, locked ? null : t.body, t.revision, t.preview, t.price,
                t.price > 0 ? t.owner.getName() : null, locked, false, paused, plan.steps().size(),
                days, (int)plan.notes().lines().filter(s -> !s.isBlank()).count(), t.id, locked && purchased != null);
    }

    private Offer copy(TemplatePurchase p) {
        return new Offer(p.title, p.body, 0, null, p.price, null, false, true,
                false, 0, 0, 0, p.sourceId == null ? 0 : p.sourceId, false);
    }

    public Document shared(Member viewer, UUID key) {
        Offer offer = offer(viewer, key);
        allowed(!offer.locked);
        return new Document(offer.title, offer.body, offer.revision);
    }

    private TemplatePurchase receipt(Member me, String key, boolean version) {
        return em.createQuery("from TemplatePurchase p where p.buyer=:me and "
                        + (version ? "p.versionKey=:key" : "p.edition=:key"), TemplatePurchase.class)
                .setParameter("me", me).setParameter("key", key).getSingleResultOrNull();
    }

    public List<TemplatePlan.Step> preview(Member me, Long templateId, UUID key, java.time.LocalDate start) {
        return preview(me, templateId, key, start, null);
    }

    public List<TemplatePlan.Step> preview(Member me, Long templateId, UUID key, java.time.LocalDate start, Long templateRevision) {
        require((key == null) != (templateId == null), "템플릿을 선택해 주세요.");
        Document doc = key == null ? own(me, templateId) : shared(me, key);
        if (key == null && templateRevision != null) checkRevision(doc.revision, templateRevision);
        return TemplatePlan.read(doc.body, start).steps();
    }

    public void settings(Member me, long id, Settings input) {
        PlanTemplate t = own(me, id, LockModeType.PESSIMISTIC_WRITE);
        checkRevision(t.revision, input.revision);
        t.starred = input.starred;
        t.tags = input.tags == null || input.tags.isBlank() ? null : text(input.tags, 120);
    }

    public List<Snapshot> revisions(Member me, long id) {
        return em.createQuery("""
                select r.id,r.title,r.savedAt from TemplateRevision r where r.template=:t order by r.id desc
                """, Snapshot.class).setParameter("t",own(me,id,LockModeType.NONE)).setMaxResults(30).getResultList();
    }

    public Document snapshot(Member me, long id, long snapshot) {
        PlanTemplate t = own(me, id, LockModeType.NONE);
        TemplateRevision r = found(em.createQuery("from TemplateRevision r where r.template=:t and r.id=:id",TemplateRevision.class)
                .setParameter("t", t).setParameter("id",snapshot).getSingleResultOrNull());
        return new Document(r.title, r.body, t.revision);
    }

    private Document document(PlanTemplate t) {
        return new Document(t.title, t.body, t.revision);
    }

    static void checkRevision(long actual, long expected) {
        if (actual != expected) throw new ResponseStatusException(HttpStatus.CONFLICT, "내용이 변경됐어요. 다시 열어 주세요.");
    }

    private String earlierEdition(PlanTemplate t, String body) {
        // SQL collations can ignore case or accents. Reuse a key only for identical saved text.
        List<Object[]> versions = em.createQuery("""
                select distinct r.versionKey,r.body from TemplateRevision r
                where r.template=:template and r.versionKey is not null and r.body=:body
                """,Object[].class).setParameter("template",t).setParameter("body",body).getResultList();
        for (Object[] row : versions) if (body.equals(row[1])) return (String)row[0];
        // Older snapshots did not retain the key. The original receipt still has the body.
        List<Object[]> orders = em.createQuery("""
                select distinct p.versionKey,p.body from TemplatePurchase p
                where p.sourceId=:id and p.versionKey is not null and p.body=:body
                """,Object[].class).setParameter("id",t.id).setParameter("body",body).getResultList();
        for (Object[] row : orders) if (body.equals(row[1])) return (String)row[0];
        return null;
    }

    public long save(Member me, Long id, Document input) {
        PlanTemplate template = id == null ? new PlanTemplate() : own(me, id, LockModeType.PESSIMISTIC_WRITE);
        checkRevision(template.revision, input.revision);
        String title = text(input.title, 120);
        String body = text(input.body, 20_000);
        TemplatePlan.read(body, ServiceTime.today());
        if (id != null && (!title.equals(template.title) || !body.equals(template.body))) {
            TemplateRevision old = new TemplateRevision();
            old.template = template;
            old.title = template.title;
            old.body = template.body;
            old.versionKey = template.versionKey;
            old.savedAt = ServiceTime.now();
            em.persist(old);
            if (!body.equals(template.body)) template.versionKey = earlierEdition(template,body);
        }
        template.title = title;
        template.body = body;
        // A previous post/link must never expose a later private edit.
        template.unpublish();
        if (id == null) {
            template.owner = me;
            em.persist(template);
        }
        return template.id;
    }

    public void share(Member me, long id, Share input) {
        PlanTemplate template = own(me, id, LockModeType.PESSIMISTIC_WRITE);
        checkRevision(template.revision, input.revision);
        if (!input.shared) template.unpublish();
        else if (template.shareKey == null) {
            checkPublication(em,template);
            template.shareKey = UUID.randomUUID().toString();
        }
    }

    public void delete(Member me, long id) {
        em.remove(own(me, id, LockModeType.PESSIMISTIC_WRITE));
    }
}
