package spring.study.studio.roof;

import jakarta.persistence.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import spring.study.member.entity.Member;

@Entity
@Table(name="roof_tile")
public class RoofTile {
    @Id int slot;
    @ManyToOne(optional=false,fetch=FetchType.LAZY) @JoinColumn(name="owner_id")
    @OnDelete(action=OnDeleteAction.CASCADE) Member owner;
    int decoration;
    @Version long revision;
}
