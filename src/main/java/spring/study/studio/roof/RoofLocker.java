package spring.study.studio.roof;

import jakarta.persistence.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import spring.study.member.entity.Member;
import java.time.LocalDate;

@Entity
@Table(name="roof_locker")
public class RoofLocker {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) Long id;
    @OneToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="member_id",unique=true)
    @OnDelete(action=OnDeleteAction.CASCADE) Member member;
    int coins;
    int owned;
    int fish;
    int catches;
    long bite;
    LocalDate questDay;
    int claimed;
    String badge="";
    String title="";
    String tiles="00000000000000000000";
    String lastRaid;
    LocalDate raidDay;
    int raids;

    boolean has(int position) { return (owned & (1<<position))!=0; }
}
