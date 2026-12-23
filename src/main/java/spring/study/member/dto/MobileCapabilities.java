package spring.study.member.dto;

import java.util.List;

public record MobileCapabilities(List<String> features) {
    public static final MobileCapabilities CURRENT = new MobileCapabilities(List.of(
            "bookmarks", "weekReview", "collectionTotal", "memberContact", "transferRecipients",
            "adminChatRooms", "recurringTodos", "bugReports", "memoHistory", "personalHub", "recommendedVideo",
            "profileInfo", "rooftopCount", "boardMatches", "adminRoomPages",
            "deviceSessions", "pushPreferences", "mobilePush", "chatReceipt", "chatClients", "chatSync", "chatFiles", "callHistory", "organizer", "memberStudio", "projects", "studioActivity", "templateStore"));
}
