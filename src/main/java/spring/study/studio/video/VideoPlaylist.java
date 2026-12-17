package spring.study.studio.video;

import jakarta.persistence.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import spring.study.member.entity.Member;
import java.util.*;

@Entity
@Table(name="video_playlist")
public class VideoPlaylist {
    static final int MAX_TRACKS = 100;

    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) Long id;
    @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="owner_id") @OnDelete(action=OnDeleteAction.CASCADE)
    Member owner;
    @Column(length=60) String title;
    @ElementCollection
    @CollectionTable(name="playlist_track",joinColumns=@JoinColumn(name="playlist_id"))
    @OrderColumn(name="track_index")
    @Column(name="video_id")
    @OnDelete(action=OnDeleteAction.CASCADE)
    List<Integer> tracks = new ArrayList<>();
}
