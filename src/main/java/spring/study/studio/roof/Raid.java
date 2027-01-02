package spring.study.studio.roof;

import org.springframework.stereotype.Component;
import java.util.*;
import static spring.study.common.web.RequestChecks.require;
import static spring.study.common.web.RequestChecks.text;

/** One public encounter per live rooftop. Each participant acts at most once per round. */
@Component
public class Raid {
    public record View(String id,int turn,int health,int team,int players,boolean acted,long remaining,
                       boolean won,boolean eligible,int level,String log) {}
    private String id=UUID.randomUUID().toString();
    private int turn=1, health=240, team=120, shields;
    private final Set<Long> acted=new HashSet<>();
    private final Set<Long> players=new HashSet<>();
    private long deadline, resetAt;
    private String log="행동을 선택하면 전투가 시작돼요.";

    public synchronized View status(long user,int level,String lastRaid,long now) {
        advance(now);
        boolean won=health==0;
        return new View(id,turn,health,team,players.size(),acted.contains(user),Math.max(0,(resetAt>0?resetAt:deadline)-now),
                won,won && !id.equals(lastRaid) && players.contains(user),level,log);
    }

    public synchronized void act(long user,int level,String encounter,int round,String action,long now) {
        advance(now);
        require(id.equals(encounter) && turn==round && resetAt==0,"전투가 진행됐어요. 다음 턴을 확인해 주세요.");
        require(!acted.contains(user),"이미 행동한 턴입니다.");
        switch(text(action,10)) {
            case "strike" -> health=Math.max(0,health-24);
            case "shield" -> { shields+=12; health=Math.max(0,health-10); }
            case "bolt" -> { require(level>=2,"레벨 2가 필요해요."); health=Math.max(0,health-38); }
            case "heal" -> { require(level>=4,"레벨 4가 필요해요."); team=Math.min(120,team+32); }
            default -> require(false,"알 수 없는 행동입니다.");
        }
        players.add(user);
        acted.add(user);
        log="이번 턴에 "+acted.size()+"명이 행동했어요.";
        if(deadline==0) deadline=now+8000;
        if(health==0) finish(now);
    }

    private void advance(long now) {
        if(resetAt!=0 && now>=resetAt) {
            id=UUID.randomUUID().toString();
            players.clear();
            acted.clear();
            deadline=resetAt=0;
            turn=1;
            team=120;
            health=240;
            shields=0;
            log="새 바람지기가 나타났어요.";
        }
        if(deadline==0 || resetAt>0 || now<deadline) return;
        int damage=Math.max(0,(turn%3==0?24:14)-shields);
        team=Math.max(0,team-damage);
        log="바람지기의 반격으로 체력 "+damage+" 감소";
        turn++;
        acted.clear();
        shields=0;
        deadline=0;
        if(team==0 || turn>25) finish(now);
    }

    private void finish(long now) {
        resetAt=now+60000;
        log=health==0?"승리! 함께 싸운 모두에게 20코인":"전투 종료 · 다음 도전을 준비해요.";
    }
}
