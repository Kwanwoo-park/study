package spring.study.studio.roof;

import jakarta.persistence.*;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;
import spring.study.common.time.ServiceTime;
import spring.study.member.entity.Member;
import spring.study.playground.component.RooftopRoom;
import spring.study.playground.entity.BattleElement;
import spring.study.playground.repository.RoofRecordRepository;
import spring.study.studio.Marks;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import static spring.study.common.web.RequestChecks.allowed;
import static spring.study.common.web.RequestChecks.found;
import static spring.study.common.web.RequestChecks.require;
import static spring.study.common.web.RequestChecks.text;
import static spring.study.studio.MemberMark.Kind.ROOF_INVITE;

@org.springframework.stereotype.Service
@Transactional
@RequiredArgsConstructor
public class RoofActions {
    private final EntityManager em;
    private final Marks marks;
    private final RoofRecordRepository records;
    private final RooftopRoom room;
    private final Raid raid;
    private static final List<String> FISH=List.of("송사리","붕어","피라미","비단잉어","은어","황금잉어");
    private static final List<String> SHOP=List.of("🌱","🌙","🌈","💎","🏮","🌳","⛲","🏕️");
    // Existing clients refer to decorations by index. Badges precede the free garden props.
    private static final List<Integer> BADGE_PRICES = List.of(10, 20, 30, 50);

    public record Quest(String name,int coins,boolean ready,boolean claimed) {}
    public record Item(String icon,int cost,boolean owned) {}
    public record Invite(long id,String name) {}
    public record Profile(int coins,int level,List<Quest> quests,List<Item> shop,List<String> fish,int catches,
                          String badge,List<String> titles,String title,String tiles,List<Invite> visits,long biteIn) {}
    public record Change(String action,int index,int slot,String value) {}
    public record Turn(String id,int turn,String action) {}
    public record Visit(String name,String tiles) {}

    private RoofLocker locker(Member me) {
        marks.lock(me);
        RoofLocker box = em.createQuery("from RoofLocker where member=:me",RoofLocker.class).setParameter("me",me)
                .getResultList().stream().findFirst().orElse(null);
        if(box==null) {
            box=new RoofLocker();
            box.member=me;
            em.persist(box);
        }
        if(!ServiceTime.today().equals(box.questDay)) {
            box.questDay=ServiceTime.today();
            box.claimed=0;
        }
        return box;
    }

    private int level(Member me) { return 1+(int)(records.experience(me.getId())/50); }

    private List<Quest> quests(RoofLocker box) {
        List<Boolean> results = em.createQuery("""
                select distinct r.practice from RoofRecord r where r.member=:me and r.turns>0 and r.played>=:today and r.played<:tomorrow
                """,Boolean.class).setParameter("me",box.member).setParameter("today",box.questDay.atStartOfDay())
                .setParameter("tomorrow",box.questDay.plusDays(1).atStartOfDay()).getResultList();
        return List.of(new Quest("연습 상대와 한 판",10,results.contains(true),(box.claimed&1)!=0),
                new Quest("친구와 배틀 한 판",15,results.contains(false),(box.claimed&2)!=0),
                new Quest("협동 보스 격파",20,box.questDay.equals(box.raidDay),(box.claimed&4)!=0),
                new Quest("옥상 출석",5,records.existsById(box.member.getId() + ":visit:" + box.questDay),(box.claimed&8)!=0));
    }

    private List<String> titles(Member me,RoofLocker box) {
        int streak=0,best=0;
        HashSet<String> elements = new HashSet<>();
        for (Object[] r : em.createQuery("""
                select r.result,r.element,r.opponentElement from RoofRecord r where r.member=:me and r.turns>0
                order by r.played,r.eventKey
                """,Object[].class).setParameter("me",me).getResultList()) {
            streak="win".equals(r[0])?streak+1:0;
            best=Math.max(best,streak);
            if(r[1]!=null) elements.add((String)r[1]);
            if(r[2]!=null) elements.add((String)r[2]);
        }
        ArrayList<String> result = new ArrayList<>();
        if(best>0) result.add("첫 승의 별");
        if(best>=10) result.add("10연승");
        long days = records.countByMember_IdAndResult(me.getId(), "visit");
        if (days >= 7) result.add("옥상 단골");
        if (days >= 30) result.add("옥상 지킴이");
        if(elements.size()>=BattleElement.values().length) result.add("속성 마스터");
        if(box.raids>0) result.add("바람지기 사냥꾼");
        if(Integer.bitCount(box.fish)==FISH.size()) result.add("연못의 달인");
        return result;
    }

    private void equip(Member me,RoofLocker box) {
        room.wear(me.getId(),box.badge+(box.title.isEmpty()?"":"["+box.title+"] "));
    }

    public Profile profile(Member me) {
        RoofLocker box = locker(me);
        equip(me,box);
        ArrayList<Item> shop = new ArrayList<>();
        ArrayList<String> fish = new ArrayList<>();
        for (int i = 0; i < SHOP.size(); i++) {
            boolean furniture = i >= BADGE_PRICES.size();
            shop.add(new Item(SHOP.get(i), furniture ? 0 : BADGE_PRICES.get(i), furniture || box.has(i)));
        }
        for(int i=0;i<FISH.size();i++) fish.add((box.fish&(1<<i))!=0?FISH.get(i):"???");
        List<Invite> visits = marks.forTarget(ROOF_INVITE,me.getId().toString()).stream()
                .map(m->new Invite(m.getOwner().getId(),m.getOwner().getName())).toList();
        return new Profile(box.coins,level(me),quests(box),shop,fish,box.catches,box.badge,titles(me,box),box.title,
                box.tiles,visits,box.bite==0?0:Math.max(-1,box.bite-System.currentTimeMillis()));
    }

    public Map<String,String> change(Member me,Change c) {
        RoofLocker box = locker(me);
        int i=c.index;
        require(i>=0 && i<SHOP.size(),"항목 번호를 확인해 주세요.");
        String result="저장했어요.";
        switch(text(c.action,12)) {
            case "claim" -> {
                List<Quest> quests = quests(box);
                require(i<quests.size() && quests.get(i).ready && !quests.get(i).claimed,"완료한 퀘스트만 한 번 받을 수 있어요.");
                box.claimed|=1<<i;
                box.coins+=quests.get(i).coins;
            }
            case "buy" -> {
                require(i < BADGE_PRICES.size() && !box.has(i) && box.coins >= BADGE_PRICES.get(i),"보유 여부와 코인을 확인해 주세요.");
                box.coins -= BADGE_PRICES.get(i);
                box.owned|=1<<i;
            }
            case "wear" -> {
                require(i < BADGE_PRICES.size() && box.has(i),"구매한 장식만 착용할 수 있어요.");
                box.badge=box.badge.equals(SHOP.get(i))?"":SHOP.get(i);
                equip(me,box);
            }
            case "title" -> {
                require("".equals(c.value)||titles(me,box).contains(c.value),"획득한 칭호를 선택해 주세요.");
                box.title=c.value;
                equip(me,box);
            }
            case "place","clear" -> {
                require(c.slot>=0 && c.slot<box.tiles.length(),"위치를 확인해 주세요.");
                boolean clear=c.action.equals("clear");
                require(clear || i >= BADGE_PRICES.size(),"정원 소품을 선택해 주세요.");
                box.tiles=new StringBuilder(box.tiles).replace(c.slot,c.slot+1,clear?"0":String.valueOf(i)).toString();
            }
            case "invite","revoke" -> {
                Member other = found(em.createQuery("from member where email=:email",Member.class)
                        .setParameter("email",text(c.value,255)).getResultList().stream().findFirst().orElse(null));
                require(!other.getId().equals(me.getId()),"다른 회원을 지정해 주세요.");
                marks.set(me,ROOF_INVITE,other.getId().toString(),c.action.equals("invite")?"visit":null);
            }
            case "cast" -> {
                long now=System.currentTimeMillis();
                require(box.bite==0||now>box.bite+3000,"아직 낚시 중이에요.");
                box.bite=now+ThreadLocalRandom.current().nextInt(2500,6501);
                result="찌가 움직이면 3초 안에 낚아채세요.";
            }
            case "catch" -> {
                require(box.bite>0,"낚싯대를 먼저 던져 주세요.");
                long delay=System.currentTimeMillis()-box.bite;
                box.bite=0;
                if(delay>=0 && delay<=3000) {
                    int fish=ThreadLocalRandom.current().nextInt(FISH.size());
                    box.fish|=1<<fish;
                    box.catches++;
                    box.coins+=2;
                    result=FISH.get(fish)+" 획득! +2 코인";
                } else result="놓쳤어요. 한 번 더 도전하세요.";
            }
            default -> require(false,"알 수 없는 명령입니다.");
        }
        return Map.of("message",result);
    }

    public Visit visit(Member me,long owner) {
        Member member = found(em.find(Member.class,owner));
        allowed(marks.get(member,ROOF_INVITE,me.getId().toString())!=null);
        String tiles = em.createQuery("select tiles from RoofLocker where member=:member",String.class)
                .setParameter("member",member).getSingleResult();
        return new Visit(member.getName(),tiles);
    }

    public record Guest(long id,String name,String body,java.time.LocalDateTime at) {}
    public record GuestMessage(String body) {}
    public record Place(int slot,int decoration) {}
    public record Studying(String name,java.time.LocalDateTime until,boolean mine) {}
    public record Common(String tiles,List<Studying> participants,long weeklyMinutes,long goal) {}

    public List<Guest> guests(Member owner) {
        return em.createQuery("""
                select g.id,g.visitor.name,g.body,g.visitedAt from GardenEntry g
                where g.owner=:owner order by g.id desc
                """,Guest.class).setParameter("owner",owner).setMaxResults(30).getResultList();
    }

    public Visit sign(Member me,long owner,String body) {
        marks.lock(me);
        Visit garden = visit(me,owner);
        LocalDateTime now = ServiceTime.now();
        GardenEntry last = em.createQuery("""
                from GardenEntry e where e.owner.id=:owner and e.visitor=:me and e.visitedAt>=:start order by e.id desc
                """,GardenEntry.class).setParameter("owner",owner).setParameter("me",me)
                .setParameter("start",now.toLocalDate().atStartOfDay()).setMaxResults(1).getSingleResultOrNull();
        if (last==null) {
            last=new GardenEntry();
            last.owner=em.getReference(Member.class,owner);
            last.visitor=me;
            last.visitedAt=now;
            em.persist(last);
        }
        if(body!=null) last.body=text(body,160);
        return garden;
    }

    public void removeGuest(Member me,long id) {
        GardenEntry entry = found(em.find(GardenEntry.class,id));
        allowed(entry.owner.getId().equals(me.getId()));
        em.remove(entry);
    }

    @Transactional(readOnly=true)
    public Common common(Member me) {
        StringBuilder tiles = new StringBuilder("0".repeat(20));
        for (RoofTile tile : em.createQuery("from RoofTile",RoofTile.class).getResultList())
            tiles.setCharAt(tile.slot,(char)('0'+tile.decoration));
        LocalDateTime now = ServiceTime.now();
        LocalDateTime start = now.toLocalDate().with(java.time.DayOfWeek.MONDAY).atStartOfDay();
        List<Studying> active = em.createQuery("""
                select f.owner,f.endsAt from FocusSession f where f.rooftop=true and f.endsAt>:now order by f.endsAt
                """,Object[].class).setParameter("now",now).getResultList().stream().map(result->{
            Member person = (Member)result[0];
            return new Studying(spring.study.playground.component.RooftopAccess.publicName(person),
                    (java.time.LocalDateTime)result[1],me.getId().equals(person.getId()));
        }).toList();
        long minutes=em.createQuery("""
                select coalesce(sum(f.minutes),0) from FocusSession f where f.rooftop=true and f.endsAt between :start and :now
                """,Long.class).setParameter("start",start).setParameter("now",now).getSingleResult();
        return new Common(tiles.toString(),active,minutes,500);
    }

    public void place(Member me,Place edit) {
        require(edit.slot>=0 && edit.slot<20,"배치할 위치를 선택해 주세요.");
        int index=edit.decoration;
        require(index == 0 || (index >= BADGE_PRICES.size() && index < SHOP.size()),"정원 소품을 선택해 주세요.");
        RoofTile tile = em.find(RoofTile.class,edit.slot,LockModeType.PESSIMISTIC_WRITE);
        if (tile!=null) {
            allowed(tile.owner.getId().equals(me.getId()) || me.getRole()==spring.study.member.entity.Role.ADMIN);
            if (index==0) em.remove(tile);
            else tile.decoration=index;
        } else if (index!=0) {
            RoofTile fresh = new RoofTile();
            fresh.slot=edit.slot;
            fresh.decoration=index;
            fresh.owner=me;
            em.persist(fresh);
        }
    }

    public Raid.View state(Member me) {
        List<String> last = em.createQuery("select lastRaid from RoofLocker where member=:me",String.class)
                .setParameter("me",me).getResultList();
        return raid.status(me.getId(),level(me),last.isEmpty()?null:last.get(0),System.currentTimeMillis());
    }

    public Raid.View turn(Member me,Turn turn) {
        RoofLocker box = locker(me);
        int level=level(me);
        long now=System.currentTimeMillis();
        if("reward".equals(turn.action)) {
            Raid.View view = raid.status(me.getId(),level,box.lastRaid,now);
            require(view.eligible() && view.id().equals(turn.id),"이미 받았거나 전투 보상 시간이 지났어요.");
            box.lastRaid=view.id();
            box.coins+=20;
            box.raidDay=ServiceTime.today();
            box.raids++;
        } else raid.act(me.getId(),level,turn.id,turn.turn,turn.action,now);
        return raid.status(me.getId(),level,box.lastRaid,now);
    }
}
