package spring.study.playground.component;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/** Everyone sees the same lights and any player can take the next step. */
final class RooftopLights {
    record View(String phase, int lit, int progress, int length) {}

    private final List<Integer> sequence = new ArrayList<>();
    private String phase = "idle";
    private int progress;
    private int lit = -1;
    private long started;
    private long lastStep;

    void start(long now) {
        if ("show".equals(phase) || "play".equals(phase)) return;
        int length = "won".equals(phase) ? Math.min(6, sequence.size() + 1) : 3;
        sequence.clear();
        for (int i = 0; i < length; i++) sequence.add(ThreadLocalRandom.current().nextInt(4));
        started = now;
        progress = 0;
        lit = -1;
        phase = "show";
    }

    void advance(long now) {
        if ("show".equals(phase)) {
            long elapsed = now - started - 600;
            if (elapsed < 0) return;
            int index = (int) (elapsed / 850);
            if (index < sequence.size()) {
                lit = elapsed % 850 < 550 ? sequence.get(index) : -1;
            } else {
                phase = "play";
                lit = -1;
                lastStep = now;
            }
        } else if ("play".equals(phase)) {
            if (now - lastStep > 45_000) phase = "idle";
            if (now - lastStep > 450) lit = -1;
        }
    }

    void step(int pad, long now) {
        if (!"play".equals(phase)) return;
        lastStep = now;
        lit = pad;
        if (sequence.get(progress) != pad) {
            phase = "lost";
        } else if (++progress == sequence.size()) {
            phase = "won";
        }
    }

    View view() {
        return new View(phase, lit, progress, sequence.size());
    }
}
