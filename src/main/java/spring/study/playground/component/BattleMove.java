package spring.study.playground.component;

import spring.study.playground.entity.BattleElement;

import java.util.EnumMap;
import java.util.Map;

import static spring.study.playground.entity.BattleElement.*;

enum BattleMove {
    PULSE, METEOR, SHIELD, BLOOM,
    TIDE(WATER, 18, 0), FLAME(FIRE, 10, 0), QUAKE(EARTH, 24, 32),
    GUST(AIR, 22, 36), VOLT(ELECTRIC, 24, 0), ROOT(GRASS, 22, 0);

    // The same rounded numbers drive the server and the skill preview on both clients.
    record Power(int percent, int damage, int boosted) {}
    record Skill(BattleMove move, Map<BattleElement, Power> vs) {}

    static final Map<BattleElement, Skill> SKILLS = skills();

    final BattleElement element;
    private final int damage;
    private final int boosted;

    BattleMove() {
        this(null, 0, 0);
    }

    BattleMove(BattleElement element, int damage, int boosted) {
        this.element = element;
        this.damage = damage;
        this.boosted = boosted;
    }

    private static Map<BattleElement, Skill> skills() {
        EnumMap<BattleElement, Skill> skills = new EnumMap<>(BattleElement.class);
        for (BattleMove move : values()) {
            if (move.element == null) continue;
            EnumMap<BattleElement, Power> vs = new EnumMap<>(BattleElement.class);
            for (BattleElement rival : BattleElement.values()) {
                int percent = move.element.powerAgainst(rival);
                int damage = Math.round(move.damage * percent / 100f);
                int boosted = Math.round(move.boosted * percent / 100f);
                vs.put(rival, new Power(percent, damage, boosted));
            }
            skills.put(move.element, new Skill(move, Map.copyOf(vs)));
        }
        return Map.copyOf(skills);
    }

    boolean costsStars() {
        return this == METEOR || element != null;
    }

    int hit(BattleMove defense, Power power) {
        if (defense == SHIELD) return this == QUAKE ? power.boosted() : 0;
        return switch (this) {
            case PULSE -> 20;
            case METEOR -> 44;
            case SHIELD -> defense == BLOOM || defense == QUAKE ? 0 : 12;
            case BLOOM, FLAME -> 0;
            case GUST -> defense.costsStars() ? power.boosted() : power.damage();
            case QUAKE, TIDE, VOLT, ROOT -> power.damage();
        };
    }
}
