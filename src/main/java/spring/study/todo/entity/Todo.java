package spring.study.todo.entity;

import spring.study.common.time.ServiceTime;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import spring.study.common.entity.BasetimeEntity;
import spring.study.member.entity.Member;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Getter
@Entity(name = "todo")
@DynamicUpdate
@Table(name = "todo", uniqueConstraints = @UniqueConstraint(name = "uk_todo_occurrence", columnNames = {"series_id", "scheduled_for"}), indexes = {
        @Index(name = "idx_todo_member_id", columnList = "member_id, id"),
        @Index(name = "idx_todo_member_completed_id", columnList = "member_id, completed, id"),
        @Index(name = "idx_todo_member_completed_at", columnList = "member_id, completed, completed_at, id"),
        @Index(name = "idx_todo_member_due_date", columnList = "member_id, completed, due_date, id"),
        @Index(name = "idx_todo_due_notification", columnList = "due_date, completed, id")
})
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Todo extends BasetimeEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "member_id", nullable = false)
    private Member member;

    @Column(nullable = false, length = 255)
    private String content;

    @Column(nullable = false)
    private boolean completed;

    @Column(name = "completed_at")
    private LocalDateTime completedAt;

    @Column(name = "due_date")
    private LocalDate dueDate;

    @Column(name = "due_notified_on")
    private LocalDate dueNotifiedOn;

    @Column(length = 500)
    private String sourceUrl;

    @ManyToOne(fetch = FetchType.LAZY)
    @OnDelete(action = OnDeleteAction.CASCADE)
    @JoinColumn(name = "series_id")
    private TodoSeries series;

    @Column(name = "scheduled_for")
    private LocalDate scheduledFor;

    public void schedule(TodoSeries series, LocalDate date) {
        this.series = series;
        this.scheduledFor = date;
        this.dueDate = date;
    }

    public static String validateContent(String content) {
        if (content == null || content.isBlank()) throw new IllegalArgumentException("할 일을 입력해주세요");
        if (content.length() > 255) throw new IllegalArgumentException("할 일은 255자 이하여야 합니다");

        return content.strip();
    }

    @Builder
    public Todo(Long id, Member member, String content, boolean completed) {
        this.id = id;
        this.member = member;
        this.content = content;
        changeCompleted(completed);
    }

    public void changeContent(String content) {
        this.content = content;
    }

    public void changeDueDate(LocalDate dueDate) {
        remindAt = null;
        this.dueDate = dueDate;
    }

    public void attachSource(String url) {
        this.sourceUrl = url;
    }

    public void changeCompleted(boolean completed) {
        if (completed) remindAt = null;
        if (this.completed == completed) return;

        this.completed = completed;
        this.completedAt = null;
        if (completed) this.completedAt = ServiceTime.now();
    }

    @Column(name = "remind_at")
    private LocalDateTime remindAt;

    public void remindAt(LocalDateTime time) {
        this.remindAt = time;
    }
}
