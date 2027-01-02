package spring.study.studio.project;

import jakarta.persistence.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import spring.study.board.entity.Board;
import spring.study.member.entity.Member;
import spring.study.memo.entity.Memo;
import spring.study.studio.social.RoomTask;
import spring.study.todo.entity.Todo;

// The foreign keys point to the originals. Removing a link never removes its source.
@Entity
@Table(name = "project_item", uniqueConstraints = {
        @UniqueConstraint(name = "uk_project_board", columnNames = {"project_id","board_id"}),
        @UniqueConstraint(name = "uk_project_memo", columnNames = {"project_id","memo_id"})
})
public class ProjectItem {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    @JoinColumn(name = "project_id")
    WorkProject project;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    @JoinColumn(name = "author_id")
    Member author;

    @ManyToOne(fetch = FetchType.LAZY)
    @OnDelete(action = OnDeleteAction.CASCADE)
    @JoinColumn(name = "board_id")
    Board board;

    @ManyToOne(fetch = FetchType.LAZY)
    @OnDelete(action = OnDeleteAction.CASCADE)
    @JoinColumn(name = "memo_id")
    Memo memo;

    @OneToOne(fetch = FetchType.LAZY)
    @OnDelete(action = OnDeleteAction.CASCADE)
    @JoinColumn(name = "todo_id")
    Todo todo;

    @OneToOne(fetch = FetchType.LAZY)
    @OnDelete(action = OnDeleteAction.CASCADE)
    @JoinColumn(name = "room_task_id")
    RoomTask roomTask;

    boolean doing;
    long priorityOrder;
    @Column(columnDefinition = "TEXT") String description;
    @Version long revision;

    protected ProjectItem() {}

    ProjectItem(WorkProject project, Member author) {
        this.project = project;
        this.author = author;
    }

    boolean canUnlink(Member member) {
        return project.managedBy(member) || author.getId().equals(member.getId())
                || (roomTask != null && roomTask.canRemove(member));
    }

    boolean canEditDescription(Member member) {
        return todo != null || (roomTask != null && roomTask.canEdit(member));
    }

    String taskState() {
        if (todo == null) return roomTask.state();
        return todo.isCompleted() ? "DONE" : doing ? "DOING" : "OPEN";
    }

    String taskTitle() {
        return todo != null ? todo.getContent() : roomTask.body();
    }

    private long position() {
        return priorityOrder == 0 ? id : priorityOrder;
    }

    void swapPosition(ProjectItem adjacent) {
        long previous = position();
        priorityOrder = adjacent.position();
        adjacent.priorityOrder = previous;
    }
}
