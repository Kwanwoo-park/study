package spring.study.studio.ops;

import jakarta.persistence.*;
import java.time.LocalDate;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import spring.study.member.entity.Member;

@Entity
@Table(name="studio_active_day",uniqueConstraints=@UniqueConstraint(columnNames={"visited","member_id"}))
public class ActiveDay {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) Long id;
    @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="member_id")
    @OnDelete(action=OnDeleteAction.CASCADE) Member member;
    LocalDate visited;
}
