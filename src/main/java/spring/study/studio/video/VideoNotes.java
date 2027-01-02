package spring.study.studio.video;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import spring.study.member.entity.Member;
import spring.study.recommendation.dto.VideoItem;
import spring.study.recommendation.entity.RecommendedVideo;
import spring.study.studio.Marks;
import spring.study.studio.MemberMark;
import java.util.*;
import static spring.study.common.web.RequestChecks.found;
import static spring.study.common.web.RequestChecks.require;
import static spring.study.studio.MemberMark.Kind.VIDEO_NOTE;

@Service
@RequiredArgsConstructor
@Transactional
public class VideoNotes {
    private final EntityManager em;
    private final Marks marks;

    public record Edit(int at,String body,boolean task) {}
    public record Link(long memo,int video,int at,boolean available) {}

    @Transactional(readOnly = true)
    public VideoReference videoAt(int id, int at) {
        VideoItem item = VideoItem.from(found(em.find(RecommendedVideo.class, id)));
        require(item.durationSeconds() == null || at <= item.durationSeconds(), "영상 시점을 확인해 주세요.");
        return VideoReference.at(item, at);
    }

    public void link(Member owner, Long memoId, int videoId, int at) {
        marks.set(owner, VIDEO_NOTE, memoId.toString(), videoId + ":" + at);
    }

    @Transactional(readOnly=true)
    public List<Link> links(Member me) {
        List<MemberMark> notes = marks.mine(me,VIDEO_NOTE);
        if (notes.isEmpty()) return List.of();
        List<Integer> ids = notes.stream().map(m->Integer.parseInt(m.getLabel().split(":")[0])).distinct().toList();
        HashSet<Integer> available = new HashSet<>(
                em.createQuery("select v.id from RecommendedVideo v where v.id in :ids",Integer.class)
                .setParameter("ids",ids).getResultList());
        return notes.stream().map(m->{
            String[] parts=m.getLabel().split(":");
            int id=Integer.parseInt(parts[0]);
            return new Link(Long.parseLong(m.getTarget()),id,Integer.parseInt(parts[1]),available.contains(id));
        }).toList();
    }
}
