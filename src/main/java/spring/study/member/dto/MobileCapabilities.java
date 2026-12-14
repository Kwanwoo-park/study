package spring.study.member.dto;

import java.util.List;

public record MobileCapabilities(List<String> features) {
    public static final MobileCapabilities CURRENT = new MobileCapabilities(List.of(
            "bookmarks", "weekReview", "collectionTotal", "memberContact", "transferRecipients",
            "adminChatRooms", "recurringTodos", "bugReports", "dailyQuote", "recommendedVideo"));
}
