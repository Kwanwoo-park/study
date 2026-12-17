package spring.study.studio.work;

import jakarta.persistence.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import spring.study.member.entity.Member;
import spring.study.memo.entity.Memo;

@Entity
@Table(name="memo_grant",uniqueConstraints=@UniqueConstraint(columnNames={"memo_id","recipient_id"}))
public class MemoGrant {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) Long id;
    @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="memo_id")
    @OnDelete(action=OnDeleteAction.CASCADE) Memo memo;
    @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="recipient_id")
    @OnDelete(action=OnDeleteAction.CASCADE) Member recipient;
    boolean editable;
}
