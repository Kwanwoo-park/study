package spring.study.todo.entity;

import spring.study.common.time.ServiceTime;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import spring.study.member.entity.Member;

import java.time.LocalDate;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "todo_series", indexes = @Index(name = "idx_todo_series_due", columnList = "next_due, id"))
public class TodoSeries {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "member_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private Member member;

    @Column(nullable = false, length = 255)
    private String content;

    @Column(length = 500)
    private String sourceUrl;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private TodoFrequency frequency;

    @Column(name = "next_due")
    private LocalDate nextDue;

    public TodoSeries(Member member, String content, String sourceUrl, TodoFrequency frequency, LocalDate firstDue) {
        if (firstDue == null || firstDue.getYear() < 1000 || firstDue.getYear() > 9999) {
            throw new IllegalArgumentException("반복할 첫 마감일을 선택해주세요");
        }
        this.member = member;
        this.content = Todo.validateContent(content);
        this.sourceUrl = sourceUrl;
        this.frequency = frequency;
        this.nextDue = frequency.next(firstDue, ServiceTime.today());
    }

    public void advance() {
        nextDue = frequency.next(nextDue, nextDue);
    }

    public void stop() {
        nextDue = null;
    }
}
