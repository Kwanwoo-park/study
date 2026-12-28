package spring.study.member.dto;

import spring.study.board.dto.BoardSearchCard;

import java.util.LinkedHashMap;
import java.util.List;

/** Shared response shape for the personal hub and the workspace search. */
public record HubSection(String title, List<Item> items) {
    public record Item(String type, String id, String label, String detail, String messageId) {
        public Item(String type, Object id, String label, String detail) {
            this(type, id.toString(), label, detail, null);
        }
    }

    public static void add(List<HubSection> sections, String title, List<Item> items) {
        if (!items.isEmpty()) sections.add(new HubSection(title, items));
    }

    public static List<Item> boardItems(List<BoardSearchCard> cards) {
        // A matching post and its matching comments should link to just one post.
        LinkedHashMap<Long, Item> matches = new LinkedHashMap<>();
        for (BoardSearchCard card : cards) {
            card.hits().forEach(hit -> matches.computeIfAbsent(hit.boardId(), id -> new Item("BOARD", id, hit.author(), hit.text())));
        }
        return List.copyOf(matches.values());
    }
}
