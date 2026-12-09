package spring.study.game.dto;

import java.util.List;
import java.time.LocalDate;
import spring.study.common.entity.CommonVisibility;
import spring.study.member.entity.Member;

public record GameLeaderboard(List<Entry> leaders, PersonalRecord personal, Weekly weekly) {
    public GameLeaderboard(List<Entry> leaders, PersonalRecord personal) {
        this(leaders, personal, null);
    }

    public static String visibleName(Member member) {
        if (member.getVisibility() != CommonVisibility.PUBLIC || member.isAccessBlocked()) return "비공개 회원";
        String name = member.getName();
        return name == null || name.isBlank() ? "이름 없는 회원" : name;
    }

    public record Entry(long rank, String name, int score) {}

    public record PersonalRecord(long rank, int score) {}

    public record Weekly(LocalDate start, List<Entry> leaders, PersonalRecord personal, Long previousRank) {}
}
