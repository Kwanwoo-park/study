package spring.study.playground.component;

import org.springframework.stereotype.Component;
import spring.study.playground.entity.AvatarLook;
import spring.study.playground.entity.AvatarPosition;
import spring.study.playground.entity.AvatarProfile;
import spring.study.playground.entity.BattleElement;

import java.io.IOException;
import java.util.*;

import static spring.study.playground.component.RooftopMap.GARDEN;

@Component
@lombok.extern.slf4j.Slf4j
public class RooftopRoom {
    public static final int CAPACITY = 8;
    private static final double WALK_SPEED = 4.4;
    private static final double BENCH_EXIT = .85;
    private static final Set<String> GESTURES = Set.of("wave", "clap", "dance", "sit");
    private final Map<String, Player> players = new LinkedHashMap<>();
    private final Map<Long, AvatarPosition> pendingPositions = new HashMap<>();
    private final List<Line> pendingChat = new ArrayList<>();
    private RooftopLights lights = new RooftopLights();
    private boolean rosterChanged;
    private long revision;
    private long lastTick;
    private RooftopLights.View lastLights = lights.view();

    private final RooftopJournal journal;
    private final Map<String, List<Outcome>> results = new LinkedHashMap<>();
    private final Set<String> awaitingStorage = new HashSet<>();

    public RooftopRoom(RooftopJournal journal) {
        this.journal = journal;
        for (List<Outcome> match : journal.recover()) results.put(match.get(0).id(), match);
    }

    public record Pose(String id, String name, AvatarLook look, double x, double z, double angle,
                       boolean walking, boolean seated, boolean waving, String gesture, String voiceId, boolean battling,
                       BattleElement element) {}
    public record Line(String id, String from, String name, String text) {}
    record Speaker(String id, String name) {}
    record VoiceRoute(String connection, String from) {}
    record BattleUpdate(String connection, RooftopBattle.View view) {}
    record Frame(long revision, List<Pose> players, List<Line> chat, RooftopLights.View lights) {}
    record Admission(String self, int capacity, RooftopMap map, Frame state, String characterName,
                     Map<BattleElement, BattleMove.Skill> skills) {}

    public synchronized int size() {
        return players.size();
    }

    synchronized Admission enter(String connection, long member, String defaultName, AvatarProfile avatar) {
        if (players.values().stream().anyMatch(p -> p.member == member)) {
            throw new AdmissionDenied(4009, "Already joined");
        }
        if (size() >= CAPACITY) throw new AdmissionDenied(4008, "Rooftop full");
        Player player = new Player(member, defaultName, avatar);
        player.lastCaptured = pendingPositions.getOrDefault(member, avatar.position());
        if (!restore(player, player.lastCaptured)) placeAtEntrance(player);
        player.pad = GARDEN.padAt(player.x, player.z);
        players.put(connection, player);
        refresh();
        return new Admission(player.id, CAPACITY, GARDEN, frame(true, null), avatar.characterName(), BattleMove.SKILLS);
    }

    private boolean restore(Player player, AvatarPosition position) {
        if (position == null || !position.isValid()) return false;
        double x = position.x();
        double z = position.z();
        // A bench centre can only be reached by sitting. Reclaim it if it is still free.
        for (RooftopMap.Point bench : GARDEN.benches()) {
            if (bench.x() == x && bench.z() == z) {
                if (seatTaken(bench)) z += BENCH_EXIT;
                else player.seat = bench;
                break;
            }
        }
        if (player.seat == null && !GARDEN.walkable(x, z)) return false;
        player.x = x;
        player.z = z;
        player.angle = position.angle();
        return true;
    }

    private void placeAtEntrance(Player player) {
        for (int slot = 0; slot < CAPACITY; slot++) {
            double x = -8.7 + (slot % 4) * 1.1;
            double z = -2.6 + (slot / 4) * 1.1;
            if (slot == CAPACITY - 1 || players.values().stream().noneMatch(p -> Math.hypot(p.x - x, p.z - z) < .6)) {
                player.x = x;
                player.z = z;
                return;
            }
        }
    }

    synchronized void refresh() {
        rosterChanged = true;
    }

    Long leave(String connection) {
        Player player;
        List<Outcome> match = List.of();
        synchronized (this) {
            player = players.get(connection);
            if (player == null) return null;
            if (player.battle != null) {
                player.battle.leave(player.id);
                match = finish(player.battle);
            }
            players.remove(connection);
            rosterChanged = true;
            if (players.isEmpty()) {
                pendingChat.clear();
                lights = new RooftopLights();
                lastTick = 0;
            }
            pendingPositions.put(player.member, player.position());
        }
        persist(match);
        return player.member;
    }

    synchronized Map<Long, AvatarPosition> positionsToSave() {
        for (Player player : players.values()) {
            AvatarPosition current = player.position();
            if (!current.equals(player.lastCaptured)) {
                player.lastCaptured = current;
                pendingPositions.put(player.member, current);
            }
        }
        return Map.copyOf(pendingPositions);
    }

    synchronized AvatarPosition pendingPosition(long member) {
        return pendingPositions.get(member);
    }

    synchronized void positionSaved(long member, AvatarPosition position) {
        // The player may have left at a newer position while this write was in progress.
        pendingPositions.remove(member, position);
    }

    synchronized void move(String connection, double dx, double dz, long now) {
        Player p = players.get(connection);
        if (p == null || !Double.isFinite(dx) || !Double.isFinite(dz)) return;
        double magnitude = Math.max(1, Math.hypot(dx, dz));
        p.dx = dx / magnitude;
        p.dz = dz / magnitude;
        p.inputUntil = now + 1250;
        if ((p.dx != 0 || p.dz != 0) && p.seat != null) stand(p);
    }

    synchronized void sit(String connection) {
        Player p = players.get(connection);
        if (p == null) return;
        if (p.seat != null) {
            stand(p);
            return;
        }
        for (RooftopMap.Point bench : GARDEN.benches()) {
            if (!bench.near(p.x, p.z, 2.3)) continue;
            if (seatTaken(bench)) {
                throw new IllegalArgumentException("이미 다른 회원이 앉아 있어요.");
            }
            p.seat = bench;
            p.x = bench.x();
            p.z = bench.z();
            p.dx = p.dz = p.angle = 0;
            p.walking = false;
            rosterChanged = true;
            return;
        }
        throw new IllegalArgumentException("벤치 가까이 다가가 주세요.");
    }

    private boolean seatTaken(RooftopMap.Point bench) {
        return players.values().stream().anyMatch(other -> bench.equals(other.seat));
    }

    private void stand(Player p) {
        p.z = p.seat.z() + BENCH_EXIT;
        p.seat = null;
        rosterChanged = true;
    }

    synchronized void wave(String connection, long now) {
        gesture(connection, "wave", now);
    }

    synchronized void gesture(String connection, String value, long now) {
        if (!GESTURES.contains(value))
            throw new IllegalArgumentException("지원하지 않는 동작입니다.");

        Player player = players.get(connection);
        if (player == null) return;
        player.gesture = value;
        player.waveUntil = now + ("wave".equals(value) ? 1600 : 3800);
        player.waving = true;
        rosterChanged = true;
    }

    synchronized void customize(String connection, AvatarProfile avatar) {
        Player p = players.get(connection);
        if (p != null) {
            p.avatar = avatar;
            rosterChanged = true;
        }
    }

    synchronized void updateDefaultName(String connection, String name) {
        Player p = players.get(connection);
        if (p != null && !p.defaultName.equals(name)) {
            p.defaultName = name;
            if (p.avatar.characterName() == null) rosterChanged = true;
        }
    }

    synchronized void startLights(String connection, long now) {
        Player p = players.get(connection);
        if (p == null) return;
        if (GARDEN.pads().stream().noneMatch(pad -> pad.near(p.x, p.z, 3))) {
            throw new IllegalArgumentException("색깔 발판 가까이 다가가 주세요.");
        }
        lights.start(now);
    }

    synchronized void startBattle(String connection, String target, long now) {
        Player host = players.get(connection);
        if (host == null) throw new IllegalStateException("옥상에 다시 입장해 주세요.");
        if (host.battle != null) throw new IllegalArgumentException("이미 배틀에 참여하고 있어요.");
        Player guest = null;
        if (target != null) {
            if (host.id.equals(target)) throw new IllegalArgumentException("다른 캐릭터를 선택해 주세요.");
            guest = players.values().stream().filter(p -> p.id.equals(target)).findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("상대가 옥상을 떠났어요."));
            if (guest.battle != null) throw new IllegalArgumentException("이미 다른 배틀에 참여 중이에요.");
            if (host.inviteAfter > now) throw new IllegalArgumentException("신청 후 10초가 지나면 다시 신청할 수 있어요.");
            host.inviteAfter = now + 10_000;
        }
        host.battle = new RooftopBattle(host.fighter(), guest == null ? null : guest.fighter(), now);
        if (guest != null) guest.battle = host.battle;
        rosterChanged = true;
    }

    void battleAction(String connection, String match, String action, int turn, String move, long now) {
        List<Outcome> result;
        synchronized (this) {
            Player player = players.get(connection);
            if (player == null || player.battle == null) throw new IllegalStateException("진행 중인 배틀이 없어요.");
            player.battle.act(player.id, match, action, turn, move, now);
            result = finish(player.battle);
        }
        persist(result);
    }

    record Outcome(String id, long member, Long opponent, long playedAt, int turns, String result,
                   boolean practice, String rival, BattleElement element, BattleElement against) {}

    // Freeze both perspectives before either player can leave or start the next match.
    private List<Outcome> finish(RooftopBattle battle) {
        if (!battle.claimResult()) return List.of();
        long at = System.currentTimeMillis();
        ArrayList<Outcome> sides = new ArrayList<>();
        for (Player player : players.values()) {
            if (player.battle != battle) continue;
            RooftopBattle.View view = battle.view(player.id, 0);
            Long opponent = players.values().stream()
                    .filter(p -> p.id.equals(view.rival().avatar().id())).map(p -> p.member).findFirst().orElse(null);
            RooftopBattle.Avatar rival = view.rival().avatar();
            sides.add(new Outcome(view.id(), player.member, opponent, at, view.resolved(), view.result(),
                    "cloud".equals(rival.id()), rival.name(), view.me().avatar().element(), rival.element()));
        }
        awaitingStorage.add(sides.get(0).id());
        return List.copyOf(sides);
    }

    // Disk I/O must not hold the room lock or expose the result before its durable copy.
    private void persist(List<Outcome> sides) {
        if (sides.isEmpty()) return;
        String id = sides.get(0).id();
        boolean saved = false;
        try {
            journal.save(sides);
            saved = true;
        } catch (IOException | SecurityException failure) {
            log.error("옥상 경기 임시 저장 실패. DB 저장 후 결과를 표시합니다.", failure);
        }
        synchronized (this) {
            results.put(id, sides);
            if (saved) awaitingStorage.remove(id);
        }
    }

    public synchronized int pendingCount() {
        return results.size();
    }

    synchronized List<List<Outcome>> pendingResults() {
        return List.copyOf(results.values());
    }

    void recorded(String match) {
        synchronized (this) {
            results.remove(match);
            awaitingStorage.remove(match);
        }
        try {
            journal.remove(match);
        } catch (IOException | SecurityException failure) {
            // A replay after restart is idempotent. Other matches can still be committed.
            log.warn("DB 저장 완료 후 옥상 경기 임시 파일을 지우지 못했습니다.", failure);
        }
    }

    public synchronized void wear(long member, String badge) {
        players.values().stream().filter(p -> p.member == member).findFirst().ifPresent(p -> {
            p.badge = badge;
            rosterChanged = true;
        });
    }

    synchronized List<RooftopBattle.Spectacle> matches(long viewer) {
        if (onlineId(viewer) == null) return List.of();
        return players.values().stream().map(p -> p.battle).filter(Objects::nonNull).distinct()
                .map(RooftopBattle::spectator).filter(Objects::nonNull).toList();
    }

    public synchronized String onlineId(Long member) {
        if (member == null) return null;
        return players.values().stream().filter(p -> p.member == member.longValue()).map(p -> p.id).findFirst().orElse(null);
    }

    List<BattleUpdate> battleUpdates(long now) {
        ArrayList<List<Outcome>> expired = new ArrayList<>();
        synchronized (this) {
            for (Player player : players.values()) {
                if (player.battle == null) continue;
                player.battle.expire(now);
                List<Outcome> match = finish(player.battle);
                if (!match.isEmpty()) expired.add(match);
            }
        }
        expired.forEach(this::persist);
        return collectUpdates(now);
    }

    // Keep each player's choice out of the public rooftop frame.
    private synchronized List<BattleUpdate> collectUpdates(long now) {
        ArrayList<BattleUpdate> updates = new ArrayList<>();
        for (Map.Entry<String, Player> entry : players.entrySet()) {
            Player player = entry.getValue();
            RooftopBattle battle = player.battle;
            if (battle == null) continue;
            if (player.battleRevision == battle.revision()) continue;
            RooftopBattle.View view = battle.view(player.id, now);
            if (awaitingStorage.contains(view.id())) continue;
            updates.add(new BattleUpdate(entry.getKey(), view));
            player.battleRevision = battle.revision();
            if (battle.finished()) {
                player.battle = null;
                player.battleRevision = 0;
                rosterChanged = true;
            }
        }
        return updates;
    }

    synchronized Speaker speaker(String connection, long memberId) {
        Player p = players.get(connection);
        if (p == null || p.member != memberId) throw new IllegalStateException("옥상에 다시 입장해 주세요.");
        return new Speaker(p.id, p.displayName());
    }

    synchronized void joinVoice(String connection, int round) {
        Player player = players.get(connection);
        if (player == null) throw new IllegalStateException("옥상에 다시 입장해 주세요.");
        if (round <= player.voiceRound) return;
        player.voiceRound = round;
        // A new enrollment on the same rooftop socket gets a different signaling address.
        player.voiceId = player.id + "." + round;
        rosterChanged = true;
    }

    synchronized void leaveVoice(String connection, int round) {
        Player player = players.get(connection);
        if (player != null && player.voiceId != null && player.voiceRound == round) {
            player.voiceId = null;
            rosterChanged = true;
        }
    }

    synchronized VoiceRoute voiceRoute(String connection, int round, String target) {
        Player sender = players.get(connection);
        if (sender == null || sender.voiceId == null || sender.voiceRound != round) return null;
        for (Map.Entry<String, Player> entry : players.entrySet()) {
            Player peer = entry.getValue();
            if (peer != sender && target.equals(peer.voiceId)) return new VoiceRoute(entry.getKey(), sender.voiceId);
        }
        return null;
    }

    synchronized void publish(Line line) {
        if (!players.isEmpty()) pendingChat.add(line);
    }

    synchronized Frame tick(long now) {
        if (players.isEmpty()) return null;
        double dt = lastTick == 0 ? 0 : Math.min(.16, Math.max(0, now - lastTick) / 1000.0);
        lastTick = now;
        lights.advance(now);
        for (Player p : players.values()) advance(p, now, dt);
        if (!rosterChanged && pendingChat.isEmpty() && lastLights.equals(lights.view())) return null;
        Frame result = frame(rosterChanged, pendingChat.isEmpty() ? null : List.copyOf(pendingChat));
        rosterChanged = false;
        pendingChat.clear();
        lastLights = result.lights();
        return result;
    }

    private void advance(Player p, long now, double dt) {
        if (p.endGesture(now)) rosterChanged = true;
        if (p.walk(now, dt)) rosterChanged = true;
        int pad = GARDEN.padAt(p.x, p.z);
        if (pad >= 0 && p.pad != pad) lights.step(pad, now);
        p.pad = pad;
    }

    private Frame frame(boolean withPlayers, List<Line> chat) {
        return new Frame(++revision, withPlayers ? players.values().stream().map(Player::pose).toList() : null,
                chat, lights.view());
    }

    static class AdmissionDenied extends RuntimeException {
        final int code;

        AdmissionDenied(int code, String reason) {
            super(reason);
            this.code = code;
        }
    }

    private static class Player {
        final String id = UUID.randomUUID().toString();
        final long member;
        final BattleElement element;
        String defaultName;
        AvatarProfile avatar;
        AvatarPosition lastCaptured;
        int voiceRound;
        String voiceId;
        double x, z, angle, dx, dz;
        boolean walking, waving;
        String gesture;
        long inputUntil, waveUntil;
        int pad = -1;
        RooftopMap.Point seat;
        RooftopBattle battle;
        int battleRevision;
        long inviteAfter = Long.MIN_VALUE;

        Player(long member, String defaultName, AvatarProfile avatar) {
            this.member = member;
            this.defaultName = defaultName;
            this.avatar = avatar;
            // The admission profile owns the element, never an outfit update.
            this.element = avatar.element() == null ? BattleElement.random() : avatar.element();
        }

        boolean endGesture(long now) {
            if (!waving || now < waveUntil) return false;
            waving = false;
            gesture = null;
            return true;
        }

        boolean walk(long now, double dt) {
            boolean wasWalking = walking;
            double oldX = x;
            double oldZ = z;
            double oldAngle = angle;
            if (now <= inputUntil && (dx != 0 || dz != 0)) {
                double nextX = x + dx * WALK_SPEED * dt;
                double nextZ = z + dz * WALK_SPEED * dt;
                if (GARDEN.walkable(nextX, z)) x = nextX;
                if (GARDEN.walkable(x, nextZ)) z = nextZ;
                angle = Math.atan2(dx, dz);
            }
            walking = x != oldX || z != oldZ;
            return walking || wasWalking || angle != oldAngle;
        }

        AvatarPosition position() {
            return new AvatarPosition(x, z, angle);
        }

        Pose pose() {
            return new Pose(id, badge + displayName(), avatar.look(), x, z, angle, walking, seat != null, waving && "wave".equals(gesture), gesture, voiceId,
                    battle != null, element);
        }

        RooftopBattle.Avatar fighter() {
            return new RooftopBattle.Avatar(id, displayName(), avatar.look(), element);
        }

        private String badge = "";

        String displayName() {
            return avatar.displayName(defaultName);
        }
    }
}
