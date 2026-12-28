package spring.study.playground.component;

import spring.study.playground.entity.AvatarLook;
import spring.study.playground.entity.BattleElement;

import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/** One rooftop match. All updates run under the owning room's lock. */
final class RooftopBattle {
    private static final long INVITE_MS = 20_000;
    private static final long TURN_MS = 30_000;
    private static final int TURN_LIMIT = 12;
    private static final int MAX_HP = 100;
    private static final int MAX_STARS = 3;
    private static final int BURN_TURNS = 3;
    private static final String CLOUD_ID = "cloud";

    record Avatar(String id, String name, AvatarLook look, BattleElement element) {}
    record Side(Avatar avatar, int hp, int stars, int heals, BattleMove last, int damage, int restored,
                int burnTurns, int burnDamage, int lostStars, boolean healBlocked) {}
    record View(String id, String phase, int turn, int resolved, int turnLimit, long remainingMs, Side me, Side rival,
                BattleMove selected, String result, String reason) {}

    // Only resolved moves are visible. Chosen actions remain private until both players commit.
    record Spectacle(String id, int turn, int resolved, Side left, Side right) {}

    Spectacle spectator() {
        if (practice || turn == 0 || finished()) return null;
        return new Spectacle(id, turn, resolved, host.side(), guest.side());
    }

    private final String id = UUID.randomUUID().toString();
    private final Fighter host;
    private final Fighter guest;
    private final boolean practice;
    private int turn;
    private int resolved;
    private int revision = 1;
    private long deadline;
    private String reason;
    private Fighter winner;

    RooftopBattle(Avatar challenger, Avatar opponent, long now) {
        practice = opponent == null;
        if (practice) opponent = new Avatar(CLOUD_ID, "몽실이", null, BattleElement.random());
        host = new Fighter(challenger, opponent.element());
        guest = new Fighter(opponent, challenger.element());
        deadline = now + INVITE_MS;
        if (practice) beginTurn(now);
    }

    private boolean claimed;

    int revision() { return revision; }

    boolean claimResult() {
        if (claimed || !finished() || turn == 0) return false;
        claimed = true;
        return true;
    }

    boolean finished() { return reason != null; }

    View view(String player, long now) {
        Fighter me = participant(player);
        Fighter rival = other(me);
        String phase = me == host ? "outgoing" : "incoming";
        if (turn > 0) phase = "playing";
        if (finished()) phase = "finished";
        return new View(id, phase, turn, resolved, TURN_LIMIT, Math.max(0, deadline - now), me.side(), rival.side(),
                finished() ? null : me.choice, result(me), reason);
    }

    private String result(Fighter me) {
        if (!finished()) return null;
        if (turn == 0) return "cancelled";
        if (winner == null) return "draw";
        return winner == me ? "win" : "loss";
    }

    void act(String player, String match, String action, int round, String move, long now) {
        Fighter me = participant(player);
        if (!id.equals(match) || finished()) throw new IllegalArgumentException("이미 종료된 배틀이에요.");
        expire(now);
        if (finished()) return;
        if (turn == 0) {
            if (me == guest && "accept".equals(action)) beginTurn(now);
            else if (me == guest && "decline".equals(action)) finish(null, "배틀 신청을 거절했어요.");
            else if (me == host && "cancel".equals(action)) finish(null, "배틀 신청을 취소했어요.");
            else throw new IllegalArgumentException("배틀 신청을 확인해 주세요.");
        } else if ("forfeit".equals(action)) {
            finish(other(me), "기권으로 배틀이 끝났어요.");
        } else if ("move".equals(action)) {
            if (round != turn || me.choice != null) throw new IllegalArgumentException("이미 행동을 선택한 턴이에요.");
            me.choose(move, other(me));
            if (host.choice != null && guest.choice != null) resolve(now);
        } else {
            throw new IllegalArgumentException("배틀이 진행 중이에요.");
        }
        revision++;
    }

    private Fighter participant(String player) {
        if (host.avatar.id().equals(player)) return host;
        if (!practice && guest.avatar.id().equals(player)) return guest;
        throw new IllegalArgumentException("참여 중인 배틀이 아니에요.");
    }

    private Fighter other(Fighter fighter) {
        return fighter == host ? guest : host;
    }

    private void beginTurn(long now) {
        turn++;
        deadline = now + TURN_MS;
        // Commit the practice opponent's move before the player can choose.
        if (practice) guest.choice = guest.practiceMove(host);
    }

    private void resolve(long now) {
        // Both effects use the same pair of choices, even on a double knockout.
        resolved = turn;
        BattleMove hostMove = host.choice;
        BattleMove guestMove = guest.choice;
        host.apply(guestMove, guest.power);
        guest.apply(hostMove, host.power);
        if (host.hp == 0 || guest.hp == 0 || turn == TURN_LIMIT) {
            Fighter leader = host.hp == guest.hp ? null : host.hp > guest.hp ? host : guest;
            finish(leader, host.hp == 0 || guest.hp == 0 ? "체력이 모두 소진됐어요." : "마지막 턴의 남은 체력으로 결정했어요.");
        } else {
            beginTurn(now);
        }
    }

    void expire(long now) {
        if (finished() || now < deadline) return;
        if (turn == 0) finish(null, "배틀 신청 시간이 지났어요.");
        else if (host.choice != null) finish(host, "선택 시간이 끝났어요.");
        else if (guest.choice != null) finish(guest, "선택 시간이 끝났어요.");
        else finish(null, "두 사람 모두 시간을 초과했어요.");
        revision++;
    }

    void leave(String player) {
        if (finished()) return;
        finish(other(participant(player)), "상대가 옥상을 떠났어요.");
        revision++;
    }

    private void finish(Fighter winner, String reason) {
        this.winner = winner;
        this.reason = reason;
        deadline = 0;
    }

    private static final class Fighter {
        final Avatar avatar;
        final BattleMove skill;
        final BattleMove.Power power;
        int hp = MAX_HP;
        int stars = 1;
        int heals = 2;
        BattleMove choice;
        BattleMove last;
        int damage;
        int restored;
        int burnTurns;
        int burnDamage;
        int lostStars;
        boolean healBlocked;

        Fighter(Avatar avatar, BattleElement rival) {
            this.avatar = avatar;
            BattleMove.Skill signature = BattleMove.SKILLS.get(avatar.element());
            skill = signature.move();
            power = signature.vs().get(rival);
        }

        Side side() {
            return new Side(avatar, hp, stars, heals, last, damage, restored, burnTurns, burnDamage, lostStars, healBlocked);
        }

        void choose(String move, Fighter rival) {
            BattleMove next;
            try {
                next = BattleMove.valueOf(move);
            } catch (IllegalArgumentException | NullPointerException invalid) {
                throw new IllegalArgumentException("기술을 선택해 주세요.");
            }
            if (next == BattleMove.METEOR && stars < MAX_STARS) throw new IllegalArgumentException("별 3개가 필요해요.");
            if (next == BattleMove.SHIELD && last == BattleMove.SHIELD) throw new IllegalArgumentException("연속으로 방어할 수 없어요.");
            if (next == BattleMove.BLOOM && (heals == 0 || hp == MAX_HP)) throw new IllegalArgumentException("지금은 회복할 수 없어요.");
            if (next.element != null && next != skill) throw new IllegalArgumentException("내 속성의 고유기만 사용할 수 있어요.");
            if (next == skill && stars == 0) throw new IllegalArgumentException("별 1개가 필요해요.");
            if (next == skill && last == skill) throw new IllegalArgumentException("고유기는 연속으로 사용할 수 없어요.");
            if (next == BattleMove.FLAME && rival.burnTurns > 0) throw new IllegalArgumentException("상대가 이미 화상 상태예요.");
            choice = next;
        }

        void apply(BattleMove rival, BattleMove.Power incoming) {
            updateResources(rival);
            recover(rival);
            damage = Math.min(rival.hit(choice, incoming), hp);
            // The shield prevents ignition but cannot put out a burn that already started.
            if (rival == BattleMove.FLAME && choice != BattleMove.SHIELD) burnTurns = BURN_TURNS;
            burnDamage = 0;
            if (burnTurns > 0) {
                burnDamage = Math.min(incoming.damage(), hp - damage);
                damage += burnDamage;
                burnTurns--;
            }
            hp -= damage;
            last = choice;
            choice = null;
        }

        private void updateResources(BattleMove rival) {
            switch (choice) {
                case PULSE, SHIELD -> stars = Math.min(MAX_STARS, stars + 1);
                case METEOR -> stars = 0;
                case BLOOM -> heals--;
                default -> stars--;
            }
            // Both players can use their starting stars before lightning drains one.
            lostStars = rival == BattleMove.VOLT && choice != BattleMove.SHIELD && stars > 0 ? 1 : 0;
            stars -= lostStars;
        }

        private void recover(BattleMove rival) {
            int amount = switch (choice) {
                case BLOOM -> 30;
                case TIDE -> rival == BattleMove.SHIELD ? 0 : 12;
                default -> 0;
            };
            healBlocked = rival == BattleMove.ROOT && amount > 0 && hp < MAX_HP;
            restored = healBlocked ? 0 : Math.min(amount, MAX_HP - hp);
            hp += restored;
        }

        BattleMove practiceMove(Fighter rival) {
            ThreadLocalRandom random = ThreadLocalRandom.current();
            if (last != BattleMove.SHIELD && random.nextInt(100) < (rival.stars == MAX_STARS ? 50 : 16)) return BattleMove.SHIELD;
            if (stars == MAX_STARS && (rival.last == BattleMove.SHIELD || random.nextBoolean())) return BattleMove.METEOR;
            if (heals > 0 && hp <= 45 && random.nextBoolean()) return BattleMove.BLOOM;
            if (stars > 0 && last != skill && (skill != BattleMove.FLAME || rival.burnTurns == 0)) {
                if (random.nextInt(100) < (power.percent() > 100 ? 50 : 30)) return skill;
            }
            return BattleMove.PULSE;
        }
    }
}
