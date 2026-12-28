package spring.study.playground.entity;

import java.util.concurrent.ThreadLocalRandom;

public enum BattleElement {
    WATER, FIRE, EARTH, AIR, ELECTRIC, GRASS;

    public static BattleElement random() {
        BattleElement[] elements = values();
        return elements[ThreadLocalRandom.current().nextInt(elements.length)];
    }

    private boolean beats(BattleElement other) {
        return switch (this) {
            case WATER -> other == FIRE || other == EARTH;
            case FIRE -> other == GRASS || other == AIR;
            case EARTH -> other == FIRE || other == ELECTRIC;
            case AIR -> other == EARTH || other == GRASS;
            case ELECTRIC -> other == WATER || other == AIR;
            case GRASS -> other == WATER || other == ELECTRIC;
        };
    }

    public int powerAgainst(BattleElement other) {
        if (beats(other)) return 120;
        return other.beats(this) ? 80 : 100;
    }
}
