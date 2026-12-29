package spring.study.studio.project;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import spring.study.common.time.ServiceTime;
import spring.study.member.entity.Member;

import java.util.List;
import java.util.UUID;

/** The facade checks membership and locks the project before changing a writer's drafts. */
@Service
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
public class ProjectDraftService {
    private static final int KEEP = 5;
    private static final String SCOPE = " from ProjectDraft d where d.project=:project and d.member=:writer";
    private static final String BY_KEY = SCOPE + " and d.editKey=:key";
    private static final String NEWEST_FIRST = SCOPE + " order by d.modifiedAt desc, d.id desc";

    private final EntityManager em;

    public List<ProjectDraft> recent(WorkProject project, Member writer) {
        return em.createQuery(NEWEST_FIRST, ProjectDraft.class)
                .setParameter("project", project).setParameter("writer", writer)
                .setMaxResults(KEEP).getResultList();
    }

    public void save(WorkProject project, Member writer, UUID key, String title, String body, long revision) {
        ProjectDraft draft = em.createQuery(BY_KEY, ProjectDraft.class)
                .setParameter("project", project).setParameter("writer", writer)
                .setParameter("key", key.toString()).getSingleResultOrNull();
        if (draft == null) {
            draft = new ProjectDraft();
            draft.project = project;
            draft.member = writer;
            draft.editKey = key.toString();
        }
        draft.title = title;
        draft.body = body;
        draft.baseRevision = revision;
        draft.modifiedAt = ServiceTime.now();
        if (draft.id == null) em.persist(draft);

        List<Long> stale = em.createQuery("select d.id" + NEWEST_FIRST, Long.class)
                .setParameter("project", project).setParameter("writer", writer)
                .setFirstResult(KEEP).getResultList();
        if (!stale.isEmpty()) {
            em.createQuery("delete from ProjectDraft d where d.id in :ids")
                    .setParameter("ids", stale).executeUpdate();
        }
    }

    public void discard(WorkProject project, Member writer, UUID key) {
        em.createQuery("delete" + BY_KEY)
                .setParameter("project", project).setParameter("writer", writer)
                .setParameter("key", key.toString()).executeUpdate();
    }
}
