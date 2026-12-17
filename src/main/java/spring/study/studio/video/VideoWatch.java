package spring.study.studio.video;

import jakarta.persistence.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import spring.study.member.entity.Member;
import spring.study.recommendation.entity.RecommendedVideo;
import java.time.LocalDateTime;

@Entity
@Table(name="video_watch", uniqueConstraints=@UniqueConstraint(columnNames={"owner_id","video_id"}))
public class VideoWatch {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) Long id;
    @ManyToOne(fetch=FetchType.LAZY, optional=false) @JoinColumn(name="owner_id") @OnDelete(action=OnDeleteAction.CASCADE)
    Member owner;
    @ManyToOne(fetch=FetchType.LAZY, optional=false) @JoinColumn(name="video_id") @OnDelete(action=OnDeleteAction.CASCADE)
    RecommendedVideo video;
    int elapsed;
    int duration;
    long watched;
    boolean finished;
    LocalDateTime lastSeen;
}
