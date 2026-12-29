package spring.study.studio.project;

import jakarta.persistence.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import spring.study.chat.entity.ChatRoom;
import spring.study.member.entity.Member;

@Entity
@Table(name = "work_project", uniqueConstraints = @UniqueConstraint(name = "uk_project_request", columnNames = {"owner_id","request_key"}))
public class WorkProject {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    @JoinColumn(name = "owner_id")
    Member owner;

    @Column(nullable = false, length = 120)
    String title;

    @Column(nullable = false, columnDefinition = "LONGTEXT")
    String body;

    boolean archived;
    @Version long revision;

    @Column(length = 36, nullable = false)
    String requestKey;

    @ManyToOne(fetch = FetchType.LAZY)
    @OnDelete(action = OnDeleteAction.CASCADE)
    @JoinColumn(name = "room_id")
    ChatRoom room;

    boolean managedBy(Member member) {
        return owner.getId().equals(member.getId()) || (room != null && room.canManage(member));
    }
}
