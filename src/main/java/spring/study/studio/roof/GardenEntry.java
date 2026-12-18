package spring.study.studio.roof;

import jakarta.persistence.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import spring.study.member.entity.Member;
import java.time.LocalDateTime;

@Entity
@Table(name="garden_entry",indexes=@Index(columnList="owner_id,id"))
public class GardenEntry {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) Long id;
    @ManyToOne(optional=false,fetch=FetchType.LAZY) @JoinColumn(name="owner_id")
    @OnDelete(action=OnDeleteAction.CASCADE) Member owner;
    @ManyToOne(optional=false,fetch=FetchType.LAZY) @JoinColumn(name="visitor_id")
    @OnDelete(action=OnDeleteAction.CASCADE) Member visitor;
    @Column(length=160) String body;
    LocalDateTime visitedAt;
}
