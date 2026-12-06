package spring.study.game.dto;

import java.util.List;

public record GameLeaderboard(List<Entry> leaders, PersonalRecord personal) {
    public record Entry(long rank, String name, int score) {}

    public record PersonalRecord(long rank, int score) {}
}
