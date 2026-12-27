package spring.study.activity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import java.io.Serializable;

@Entity
@IdClass(SearchTerm.Key.class)
@Table(name = "activity_search_term", indexes = @Index(name = "idx_activity_term", columnList = "term,board_id"))
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class SearchTerm {
    public record Key(long boardId, String term) implements Serializable {}
    @Id @Column(name = "board_id") long boardId;
    @Id @Column(length = 60) String term;

    SearchTerm(long boardId, String term) {
        this.boardId = boardId;
        this.term = term;
    }
}
