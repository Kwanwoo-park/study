package spring.study.playground.component;

import java.util.List;

public record RooftopMap(double halfWidth, double halfDepth, Point lift, Point mirror,
                         List<Point> benches, List<Point> pads, List<Planter> planters) {
    public static final RooftopMap GARDEN = new RooftopMap(10, 6, new Point(-7.2, -4.9), new Point(6.6, -4.6),
            List.of(new Point(-5, 1.4), new Point(-0.8, -4.4)),
            List.of(new Point(3.3, 0.9), new Point(5.7, 0.9), new Point(3.3, 3.3), new Point(5.7, 3.3)),
            List.of(new Planter(-9.9, 5.4, 1.15, true), new Planter(9.9, -5.6, 1.25, true),
                    new Planter(9.9, 5.6, 1.05, true), new Planter(-10, -5.8, .9, true),
                    new Planter(-3.5, -6, 1.08, false), new Planter(2.8, -6, .92, true),
                    new Planter(8.4, -5.7, .78, false), new Planter(-10, 2.3, .86, false)));

    public record Planter(double x, double z, double size, boolean tree) {
        boolean contains(double px, double pz) {
            return Math.hypot(px - x, pz - z) < size * .5 + .18;
        }
    }

    public record Point(double x, double z) {
        boolean near(double px, double pz, double radius) {
            return Math.hypot(x - px, z - pz) <= radius;
        }

        boolean inside(double px, double pz, double width, double depth) {
            return Math.abs(x - px) < width / 2 && Math.abs(z - pz) < depth / 2;
        }
    }

    boolean walkable(double x, double z) {
        if (Math.abs(x) > halfWidth || Math.abs(z) > halfDepth) return false;
        if (lift.inside(x, z, 4.4, 3.2) || mirror.inside(x, z, 2.3, .9)) return false;
        if (planters.stream().anyMatch(pot -> pot.contains(x, z))) return false;
        return benches.stream().noneMatch(bench -> bench.inside(x, z, 2.9, 1.0));
    }

    int padAt(double x, double z) {
        for (int i = 0; i < pads.size(); i++) {
            if (pads.get(i).inside(x, z, 1.7, 1.7)) return i;
        }
        return -1;
    }
}
