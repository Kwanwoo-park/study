package spring.study.playground.repository;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import spring.study.playground.entity.RoofRecord;

import java.time.LocalDateTime;
import java.util.List;

public interface RoofRecordRepository extends JpaRepository<RoofRecord, String> {
    @Query("select coalesce(sum(r.xp),0) from RoofRecord r where r.member.id = :id")
    long experience(long id);

    @Query("""
        select count(r) > 0 from RoofRecord r where r.member.id = :id and r.turns > 0
        and r.played >= :start and r.played < :end
        """)
    boolean completed(long id, LocalDateTime start, LocalDateTime end);

    @Query("""
        select r from RoofRecord r where r.member.id = :id and r.result in ('win','draw','loss') and r.practice = :practice
        order by r.played desc, r.eventKey desc
        """)
    List<RoofRecord> history(long id, boolean practice, Pageable limit);

    interface Mastery {
        String getElement();
        long getMatches();
        long getWins();
        long getXp();
    }

    @Query("""
        select r.element as element, count(r) as matches, sum(case when r.result = 'win' then 1 else 0 end) as wins,
        sum(r.xp) as xp from RoofRecord r where r.member.id = :id and r.turns > 0 group by r.element
        """)
    List<Mastery> mastery(long id);

    @Query("select a.id as player, coalesce(a.characterName, '옥상 친구') as name from PlaygroundAvatar a where a.id in :ids")
    List<Player> names(List<Long> ids);

    interface Player {
        long getPlayer();
        String getName();
    }

    interface Leader extends Player {
        long getWins();
    }

    @Query("""
        select a.id as player, coalesce(a.characterName, '옥상 친구') as name, count(r) as wins
        from RoofRecord r, PlaygroundAvatar a where r.member.id = a.id
        and r.turns > 0 and r.result = 'win' and r.practice = false and r.played >= :start and r.played < :end
        group by a.id, a.characterName order by count(r) desc, min(r.played), a.id
        """)
    List<Leader> weekly(LocalDateTime start, LocalDateTime end, Pageable limit);

    boolean existsByMember_IdAndResult(long id, String result);

    long countByMember_IdAndResult(long id, String result);
}
