package spring.study.game.entity;

public enum MiniGame {
    SYMBOLS(300, false),
    SEQUENCE(100, false),
    PAIRS(86_400_000, true);

    private final int maxScore;
    private final boolean lowerIsBetter;

    MiniGame(int maxScore, boolean lowerIsBetter) {
        this.maxScore = maxScore;
        this.lowerIsBetter = lowerIsBetter;
    }

    public boolean lowerIsBetter() {
        return lowerIsBetter;
    }

    public boolean isBetter(int score, int previous) {
        return lowerIsBetter ? score < previous : score > previous;
    }

    public boolean accepts(Integer score) {
        return score != null && score > 0 && score <= maxScore;
    }
}
