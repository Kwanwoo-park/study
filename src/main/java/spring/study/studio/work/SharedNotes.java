package spring.study.studio.work;

import jakarta.persistence.*;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;
import spring.study.member.entity.Member;
import spring.study.memo.dto.MemoResponseDto;
import spring.study.memo.entity.Memo;
import spring.study.studio.Marks;
import java.util.*;
import static spring.study.common.web.RequestChecks.allowed;
import static spring.study.common.web.RequestChecks.found;
import static spring.study.common.web.RequestChecks.require;
import static spring.study.common.web.RequestChecks.text;
import static spring.study.studio.MemberMark.Kind.MEMO_FOLDER;

@org.springframework.stereotype.Service
@RequiredArgsConstructor
@Transactional
public class SharedNotes {
    private final EntityManager em;
    private final Marks marks;

    public record Folder(String name) {}
    public record Share(String email,String role) {}
    public record Note(long id,String title,String owner,String role,String folder,List<Share> grants) {}

    @Transactional(readOnly=true)
    public List<Note> notes(Member me) {
        HashMap<String, String> folders = new HashMap<>();
        marks.mine(me,MEMO_FOLDER).forEach(f->folders.put(f.getTarget(),f.getLabel()));
        HashMap<Long, List<Share>> outgoing = new HashMap<>();
        HashMap<Long, String> incoming = new HashMap<>();
        for (MemoGrant grant : em.createQuery("""
                select g from MemoGrant g join fetch g.recipient where g.memo.owner=:me or g.recipient=:me
                """,MemoGrant.class).setParameter("me",me).getResultList()) {
            String role=grant.editable?"EDIT":"READ";
            Long id=grant.memo.getId();
            if(grant.recipient.getId().equals(me.getId())) incoming.put(id,role);
            else outgoing.computeIfAbsent(id,k->new ArrayList<>()).add(new Share(grant.recipient.getEmail(),role));
        }
        return em.createQuery("""
                select n.id,n.title,n.owner.name from Memo n where n.owner=:me
                or exists(select g.id from MemoGrant g where g.memo=n and g.recipient=:me)
                order by n.updateTime desc
                """,Object[].class).setParameter("me",me).getResultList().stream().map(r->new Note((Long)r[0],
                (String)r[1],(String)r[2],incoming.getOrDefault(r[0],"OWNER"),folders.get(r[0].toString()),
                outgoing.getOrDefault(r[0],List.of()))).toList();
    }

    private Memo access(Member me,long id,boolean edit) {
        Memo note=found(em.find(Memo.class,id,edit ? LockModeType.PESSIMISTIC_WRITE : LockModeType.PESSIMISTIC_READ));
        if(!note.getOwner().getId().equals(me.getId())) {
            MemoGrant grant = grant(note,me);
            allowed(grant!=null && (!edit || grant.editable));
        }
        return note;
    }

    private MemoGrant grant(Memo note,Member member) {
        return em.createQuery("from MemoGrant where memo=:note and recipient=:member",MemoGrant.class)
                .setParameter("note",note).setParameter("member",member).getResultList().stream().findFirst().orElse(null);
    }

    public Member ownerForRead(Member viewer, long id) {
        return access(viewer, id, false).getOwner();
    }

    public Memo lockForEdit(Member editor, long id) {
        return access(editor, id, true);
    }

    public record Change(long id, String editor, String title, String content, String afterTitle, String afterContent,
                         java.time.LocalDateTime savedAt) {}

    public List<Change> history(Member me,long id) {
        Memo note = access(me,id,false);
        // A new recipient must never see text removed before the invitation.
        allowed(note.getOwner().getId().equals(me.getId()));
        return em.createQuery("""
                select h.id,h.editor,h.title,h.content,h.afterTitle,h.afterContent,h.savedAt
                from SharedEdit h where h.memo=:note order by h.id desc
                """,Change.class).setParameter("note",note).setMaxResults(10).getResultList();
    }

    public void recordChange(Memo note, Member editor, MemoResponseDto before, MemoResponseDto after) {
        if (after.version() <= before.version()) return;
        SharedEdit edit = new SharedEdit();
        edit.memo = note;
        edit.editor = editor.getName();
        edit.savedAt = spring.study.common.time.ServiceTime.now();
        edit.title = before.title();
        edit.content = before.content();
        edit.afterTitle = after.title();
        edit.afterContent = after.content();
        em.persist(edit);
        List<Long> old = em.createQuery("select e.id from SharedEdit e where e.memo=:memo order by e.id desc", Long.class)
                .setParameter("memo", note).setFirstResult(10).getResultList();
        if (!old.isEmpty()) em.createQuery("delete from SharedEdit e where e.id in :ids").setParameter("ids", old).executeUpdate();
    }

    public void folder(Member me,long id,Folder folder) {
        access(me,id,false);
        String name=folder.name();
        marks.set(me,MEMO_FOLDER,Long.toString(id),name==null || name.isBlank()?null:text(name,50));
    }

    public void share(Member me,long id,Share request) {
        Memo note=found(em.find(Memo.class,id,LockModeType.PESSIMISTIC_WRITE));
        allowed(note.getOwner().getId().equals(me.getId()));
        require(Set.of("EDIT","READ","REMOVE").contains(text(request.role,10)),"공유 권한을 선택해 주세요.");
        Member recipient=found(em.createQuery("from member where email=:email",Member.class)
                .setParameter("email",text(request.email,255)).getResultList().stream().findFirst().orElse(null));
        require(!recipient.getId().equals(me.getId()),"다른 회원을 선택해 주세요.");
        MemoGrant grant = grant(note,recipient);
        if("REMOVE".equals(request.role)) {
            if(grant!=null) em.remove(grant);
            return;
        }
        if(grant==null) {
            grant=new MemoGrant();
            grant.memo=note;
            grant.recipient=recipient;
            em.persist(grant);
        }
        grant.editable=request.role.equals("EDIT");
    }
}
