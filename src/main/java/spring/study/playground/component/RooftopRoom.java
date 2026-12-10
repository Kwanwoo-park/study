package spring.study.playground.component;

import org.springframework.stereotype.Component;
import spring.study.playground.entity.AvatarLook;

import java.util.*;

import static spring.study.playground.component.RooftopMap.GARDEN;

@Component
public class RooftopRoom {
    public static final int CAPACITY = 8;
    private static final int HISTORY_SIZE = 30;
    private static final double WALK_SPEED = 4.4;
    private final Map<String, Player> players = new LinkedHashMap<>();
    private final Deque<ChatEntry> history = new ArrayDeque<>();
    private RooftopLights lights = new RooftopLights();
    private boolean rosterChanged;
    private boolean chatChanged;
    private long revision;
    private long lastTick;
    private RooftopLights.View lastLights = lights.view();

    public record Pose(String id, String name, AvatarLook look, double x, double z, double angle,
                       boolean walking, boolean seated, boolean waving) {}
    public record Line(String id, String from, String name, String text) {}
    record ChatEntry(long author, Line line) {}
    record Frame(long revision, List<Pose> players, List<Line> chat, RooftopLights.View lights) {}
    record Admission(String self, int capacity, RooftopMap map, Frame state) {}

    public synchronized int size() {
        return players.size();
    }

    synchronized Admission enter(String connection, long member, String name, AvatarLook look) {
        if (players.values().stream().anyMatch(p -> p.member == member)) {
            throw new AdmissionDenied(4009, "Already joined");
        }
        if (size() >= CAPACITY) throw new AdmissionDenied(4008, "Rooftop full");
        Player player = new Player(member, name, look);
        for (int slot = 0; slot < CAPACITY; slot++) {
            double x = -8.7 + (slot % 4) * 1.1;
            double z = -2.6 + (slot / 4) * 1.1;
            if (players.values().stream().noneMatch(p -> Math.hypot(p.x - x, p.z - z) < .6)) {
                player.x = x;
                player.z = z;
                break;
            }
        }
        players.put(connection, player);
        refresh();
        return new Admission(player.id, CAPACITY, GARDEN, frame(true, true));
    }

    synchronized void refresh() {
        rosterChanged = true;
        chatChanged = true;
    }

    synchronized void leave(String connection) {
        if (players.remove(connection) == null) return;
        rosterChanged = true;
        if (players.isEmpty()) {
            history.clear();
            lights = new RooftopLights();
            lastTick = 0;
        }
    }

    synchronized void move(String connection, double dx, double dz, long now) {
        Player p = players.get(connection);
        if (p == null || !Double.isFinite(dx) || !Double.isFinite(dz)) return;
        double magnitude = Math.max(1, Math.hypot(dx, dz));
        p.dx = dx / magnitude;
        p.dz = dz / magnitude;
        p.inputUntil = now + 650;
        if ((p.dx != 0 || p.dz != 0) && p.seat != null) stand(p);
    }

    synchronized void sit(String connection) {
        Player p = players.get(connection);
        if (p == null) return;
        if (p.seat != null) {
            stand(p);
            return;
        }
        for (var bench : GARDEN.benches()) {
            if (!bench.near(p.x, p.z, 2.3)) continue;
            if (players.values().stream().anyMatch(other -> bench.equals(other.seat))) {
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

    private void stand(Player p) {
        p.z = p.seat.z() + .85;
        p.seat = null;
        rosterChanged = true;
    }

    synchronized void wave(String connection, long now) {
        Player p = players.get(connection);
        if (p != null) {
            p.waveUntil = now + 1600;
            p.waving = true;
            rosterChanged = true;
        }
    }

    synchronized void wear(String connection, AvatarLook look) {
        Player p = players.get(connection);
        if (p != null) {
            p.look = look;
            rosterChanged = true;
        }
    }

    synchronized void rename(String connection, String name) {
        Player p = players.get(connection);
        if (p != null && !p.name.equals(name)) {
            p.name = name;
            rosterChanged = true;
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

    synchronized void say(String connection, String text) {
        Player p = players.get(connection);
        if (p == null) return;
        var line = new Line(UUID.randomUUID().toString(), p.id, p.name, text);
        history.addLast(new ChatEntry(p.member, line));
        if (history.size() > HISTORY_SIZE) history.removeFirst();
        chatChanged = true;
    }

    synchronized ChatEntry reported(String connection, String id) {
        Player p = players.get(connection);
        if (p == null) throw new IllegalStateException("옥상에 다시 입장해 주세요.");
        return history.stream().filter(entry -> entry.author() != p.member && entry.line().id().equals(id))
                .findFirst().orElseThrow(() -> new IllegalArgumentException("최근 대화에서 다른 회원의 메시지를 선택해 주세요."));
    }

    synchronized Frame tick(long now) {
        if (players.isEmpty()) return null;
        double dt = lastTick == 0 ? 0 : Math.min(.16, Math.max(0, now - lastTick) / 1000.0);
        lastTick = now;
        lights.advance(now);
        for (Player p : players.values()) advance(p, now, dt);
        if (!rosterChanged && !chatChanged && lastLights.equals(lights.view())) return null;
        Frame result = frame(rosterChanged, chatChanged);
        rosterChanged = chatChanged = false;
        lastLights = result.lights();
        return result;
    }

    private void advance(Player p, long now, double dt) {
        if (p.waving && now >= p.waveUntil) {
            p.waving = false;
            rosterChanged = true;
        }
        double oldX = p.x;
        double oldZ = p.z;
        if (now <= p.inputUntil && (p.dx != 0 || p.dz != 0)) {
            double x = p.x + p.dx * WALK_SPEED * dt;
            double z = p.z + p.dz * WALK_SPEED * dt;
            if (GARDEN.walkable(x, p.z)) p.x = x;
            if (GARDEN.walkable(p.x, z)) p.z = z;
            double angle = Math.atan2(p.dx, p.dz);
            if (angle != p.angle) rosterChanged = true;
            p.angle = angle;
        }
        boolean moving = p.x != oldX || p.z != oldZ;
        if (moving || moving != p.walking) rosterChanged = true;
        p.walking = moving;
        int pad = GARDEN.padAt(p.x, p.z);
        if (pad >= 0 && p.pad != pad) lights.step(pad, now);
        p.pad = pad;
    }

    private Frame frame(boolean withPlayers, boolean withChat) {
        return new Frame(++revision, withPlayers ? players.values().stream().map(Player::pose).toList() : null,
                withChat ? history.stream().map(ChatEntry::line).toList() : null, lights.view());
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
        String name;
        AvatarLook look;
        double x, z, angle, dx, dz;
        boolean walking, waving;
        long inputUntil, waveUntil;
        int pad = -1;
        RooftopMap.Point seat;

        Player(long member, String name, AvatarLook look) {
            this.member = member;
            this.name = name;
            this.look = look;
        }

        Pose pose() {
            return new Pose(id, name, look, x, z, angle, walking, seat != null, waving);
        }
    }
}
