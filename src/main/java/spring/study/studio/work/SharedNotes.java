package spring.study.studio.work;

import jakarta.persistence.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import spring.study.member.entity.Member;
import spring.study.memo.dto.MemoContentRequestDto;
import spring.study.memo.entity.Memo;
import spring.study.memo.facade.MemoFacade;
import spring.study.studio.Marks;
import java.util.*;
import static spring.study.studio.Checks.*;
import static spring.study.studio.MemberMark.Kind.MEMO_FOLDER;

@RestController
@RequestMapping("/api/studio/notes")
@RequiredArgsConstructor
@Transactional
public class SharedNotes {
    private final EntityManager em;
    private final Marks marks;
    private final MemoFacade memos;

    public record Folder(String name) {}
    public record Share(String email,String role) {}
    public record Note(long id,String title,String owner,String role,String folder,List<Share> grants) {}

    @GetMapping @Transactional(readOnly=true)
    public List<Note> notes(@AuthenticationPrincipal Member me) {
        var folders = new HashMap<String,String>();
        marks.mine(me,MEMO_FOLDER).forEach(f->folders.put(f.getTarget(),f.getLabel()));
        var outgoing = new HashMap<Long,List<Share>>();
        var incoming = new HashMap<Long,String>();
        for (var grant:em.createQuery("""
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
        Memo note=found(em.find(Memo.class,id,LockModeType.PESSIMISTIC_READ));
        if(!note.getOwner().getId().equals(me.getId())) {
            var grant=grant(note,me);
            allowed(grant!=null && (!edit || grant.editable));
        }
        return note;
    }

    private MemoGrant grant(Memo note,Member member) {
        return em.createQuery("from MemoGrant where memo=:note and recipient=:member",MemoGrant.class)
                .setParameter("note",note).setParameter("member",member).getResultList().stream().findFirst().orElse(null);
    }

    @GetMapping("/{id}")
    public ResponseEntity<?> open(@AuthenticationPrincipal Member me,@PathVariable long id) {
        return memos.find(id,access(me,id,false).getOwner());
    }

    @PutMapping("/{id}")
    public ResponseEntity<?> save(@AuthenticationPrincipal Member me,@PathVariable long id,@RequestBody MemoContentRequestDto data) {
        require(data.version()!=null,"최신 메모를 다시 열어 주세요.");
        return memos.saveDraft(id,data,access(me,id,true).getOwner());
    }

    @PutMapping("/{id}/folder")
    public void folder(@AuthenticationPrincipal Member me,@PathVariable long id,@RequestBody Folder folder) {
        access(me,id,false);
        String name=folder.name();
        marks.set(me,MEMO_FOLDER,Long.toString(id),name==null || name.isBlank()?null:text(name,50));
    }

    @PostMapping("/{id}/share")
    public void share(@AuthenticationPrincipal Member me,@PathVariable long id,@RequestBody Share request) {
        Memo note=found(em.find(Memo.class,id,LockModeType.PESSIMISTIC_WRITE));
        allowed(note.getOwner().getId().equals(me.getId()));
        require(Set.of("EDIT","READ","REMOVE").contains(text(request.role,10)),"공유 권한을 선택해 주세요.");
        Member recipient=found(em.createQuery("from member where email=:email",Member.class)
                .setParameter("email",text(request.email,255)).getResultList().stream().findFirst().orElse(null));
        require(!recipient.getId().equals(me.getId()),"다른 회원을 선택해 주세요.");
        var grant=grant(note,recipient);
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
