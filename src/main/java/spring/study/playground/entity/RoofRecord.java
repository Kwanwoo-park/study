package spring.study.playground.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import spring.study.member.entity.Member;

import java.time.LocalDateTime;

@Getter
@Entity
@Table(name = "roof_record", indexes = {
        @Index(name = "idx_roof_history", columnList = "member_id, played"),
        @Index(name = "idx_roof_week", columnList = "played, result")})
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RoofRecord {
    @Id @Column(length = 80)
    private String eventKey;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "member_id")
    @OnDelete(action = OnDeleteAction.CASCADE)
    private Member member;

    private LocalDateTime played;
    @Column(length = 12)
    private String result;
    private int xp;
    private int turns;
    private boolean practice;

    private Long opponentId;
    @Column(length = 80)
    private String opponent;
    @Column(length = 16)
    private String element;
    @Column(length = 16)
    private String opponentElement;

    public RoofRecord(String key, Member owner, LocalDateTime played, String result, int xp) {
        eventKey = key;
        member = owner;
        this.played = played;
        this.result = result;
        this.xp = xp;
    }

    public void match(int turns, boolean practice, Long rival, String name, BattleElement mine, BattleElement theirs) {
        this.turns = turns;
        this.practice = practice;
        opponentId = rival;
        opponent = name;
        element = mine.name();
        opponentElement = theirs.name();
    }
}
