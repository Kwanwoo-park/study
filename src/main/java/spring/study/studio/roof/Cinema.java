package spring.study.studio.roof;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import spring.study.member.entity.Member;
import spring.study.playground.component.RooftopRoom;
import spring.study.recommendation.dto.VideoItem;
import spring.study.recommendation.dto.VideoLink;
import spring.study.recommendation.entity.RecommendedVideo;
import java.util.*;
import static spring.study.common.web.RequestChecks.allowed;
import static spring.study.common.web.RequestChecks.found;
import static spring.study.common.web.RequestChecks.require;
import static spring.study.common.web.RequestChecks.text;

@org.springframework.stereotype.Service
@RequiredArgsConstructor
public class Cinema {
    public record Film(int id,String name,String provider,String frame,String file) {}
    public record Vote(int id,String name,long count) {}
    public record State(Film film,boolean host,boolean playing,double position,List<Vote> votes,Integer choice,long revision) {}
    public record Command(String action,int video,double position,long revision) {}

    private final EntityManager em;
    private final RooftopRoom room;
    private final Map<Long,Film> votes=new HashMap<>();
    private Film film;
    private long host,updated,revision;
    private boolean playing;
    private double position;

    private Film film(int id) {
        VideoItem item = VideoItem.from(found(em.find(RecommendedVideo.class,id)));
        VideoLink link = found(item.link());
        return new Film(id,item.displayTitle(),link.provider(),link.playerUrl(false),link.frame()==null?link.url():null);
    }

    private void refresh(long now) {
        if(film!=null && (now-updated>20000 || room.onlineId(host)==null)) {
            film=null;
            votes.clear();
            revision++;
            playing=false;
            position=0;
        }
    }

    private List<Vote> results() {
        LinkedHashMap<Integer, Vote> counts = new LinkedHashMap<>();
        votes.forEach((user,f)->counts.compute(f.id,(key,prev)->new Vote(f.id,f.name,prev==null?1:prev.count+1)));
        return counts.values().stream().sorted(Comparator.comparingLong(Vote::count).reversed().thenComparing(Vote::id)).toList();
    }

    public synchronized State state(Member me) {
        long now=System.currentTimeMillis();
        refresh(now);
        double at=position+(playing?Math.max(0,now-updated)/1000.0:0);
        Film choice=votes.get(me.getId());
        return new State(film,film!=null && host==me.getId(),playing,at,results(),choice==null?null:choice.id,revision);
    }

    public State change(Member me,Command cmd) {
        allowed(room.onlineId(me.getId())!=null);
        String action = text(cmd.action,12);
        Film selected=Set.of("select","vote").contains(action)?film(cmd.video):null;
        return apply(me,cmd,selected);
    }

    private synchronized State apply(Member me,Command cmd,Film selected) {
        long now=System.currentTimeMillis();
        refresh(now);
        require(cmd.revision==revision,"상영 상태가 변경됐어요.");
        if("vote".equals(cmd.action)) {
            require(film!=null && selected.id!=film.id,"다음 영상을 선택해 주세요.");
            votes.put(me.getId(),selected);
            return state(me);
        }
        allowed(film==null?"select".equals(cmd.action):me.getId()==host);
        switch(cmd.action) {
            case "select","next" -> {
                if("next".equals(cmd.action)) {
                    require(!votes.isEmpty(),"다음 영상 투표가 없어요.");
                    int id=results().get(0).id;
                    selected=votes.values().stream().filter(v->v.id==id).findFirst().orElseThrow();
                }
                film=selected;
                host=me.getId();
                votes.clear();
                position=0;
                playing=false;
                revision++;
            }
            case "stop" -> { film=null; playing=false; position=0; votes.clear(); revision++; }
            case "play","pause","sync" -> {
                require(Double.isFinite(cmd.position) && cmd.position>=0 && cmd.position<=604800,"시점을 확인해 주세요.");
                position=cmd.position;
                if(!"sync".equals(cmd.action)) playing="play".equals(cmd.action);
            }
            default -> require(false,"명령을 확인해 주세요.");
        }
        updated=now;
        return state(me);
    }
}
