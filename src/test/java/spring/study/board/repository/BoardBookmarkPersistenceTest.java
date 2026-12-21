package spring.study.board.repository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.EmbeddedDatabaseConnection;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import spring.study.board.dto.BoardBookmarkDto;
import spring.study.board.dto.BoardCursor;
import spring.study.board.dto.BoardFeedPage;
import spring.study.board.dto.BoardResponseDto;
import spring.study.board.entity.Board;
import spring.study.board.entity.BoardImg;
import spring.study.board.service.BoardBookmarkService;
import spring.study.common.entity.CommonVisibility;
import spring.study.follow.entity.Follow;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=create-drop", showSql = false)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.ANY, connection = EmbeddedDatabaseConnection.H2)
@Import(BoardBookmarkService.class)
class BoardBookmarkPersistenceTest {
    @Autowired private TestEntityManager em;
    @Autowired private BoardBookmarkService bookmarks;
    @Autowired private BoardRepository boards;

    @Test
    void keysetKeepsEqualTimestampsStableAcrossAnInsertAndEnforcesVisibility() {
        Member author = member("author@example.test", "01011112222");
        Board one = em.persist(Board.builder().content("one").member(author).build());
        Board two = em.persist(Board.builder().content("two").member(author).build());
        em.flush();
        var time = java.time.LocalDateTime.of(2001, 1, 1, 12, 0);
        em.getEntityManager().createQuery("update board b set b.registerTime = :t").setParameter("t", time).executeUpdate();
        em.clear();
        var size = org.springframework.data.domain.PageRequest.of(0, 1);
        var first = boards.homeFeed(author, null, null, size);
        assertThat(first.hasNext()).isTrue();
        assertThat(first.getContent().get(0).getId()).isEqualTo(two.getId());
        var page = BoardFeedPage.from(first, BoardCursor.parse(0, 1, null), () -> boards.countHomeFeed(author), BoardResponseDto::new);
        assertThat(page.response()).containsEntry("nextCursor", 2).containsEntry("totalCount", 2L);
        var anchor = BoardCursor.parse(1, 1, page.nextBefore());
        assertThat(anchor.pageable().getOffset()).isZero();
        var newer = em.persist(Board.builder().content("newer").member(em.find(Member.class, author.getId())).build());
        em.flush();
        em.getEntityManager().createQuery("update board b set b.registerTime = :t where b.id = :id")
                .setParameter("t", time.plusMinutes(1)).setParameter("id", newer.getId()).executeUpdate();
        em.clear();
        var last = boards.homeFeed(author, anchor.time(), anchor.id(), anchor.pageable());
        assertThat(last).extracting(Board::getId).containsExactly(one.getId());
        var result = BoardFeedPage.from(last, anchor, () -> { throw new AssertionError("Keyset pages must not count the feed"); }, BoardResponseDto::new);
        assertThat(result.response()).containsEntry("nextCursor", 0).doesNotContainKeys("nextBefore", "totalCount");
        em.find(Board.class, one.getId()).changeVisibility(CommonVisibility.PRIVATE);
        assertThat(boards.profileFeed(author, false, anchor.time(), anchor.id(), size)).isEmpty();
        assertThat(boards.profileFeed(author, true, anchor.time(), anchor.id(), size)).hasSize(1);
    }

    @Test
    void sharePreviewsReflectCurrentAccessAndOnlyReturnTheFirstPhoto() {
        Member author = member("author@example.test", "01011112222");
        Member reader = member("reader@example.test", "01011113333");
        Board post = em.persist(Board.builder().content("가".repeat(150)).member(author).build());
        em.persist(BoardImg.builder().board(post).imgSrc("/img/first.webp").build());
        em.persist(BoardImg.builder().board(post).imgSrc("/img/second.webp").build());
        var ids = java.util.List.of(post.getId());
        assertThat(boards.sharedPreviews(ids, reader)).containsExactly(
                new BoardBookmarkDto(post.getId(), author.getName(), "가".repeat(120), "/img/first.webp"));
        post.changeVisibility(CommonVisibility.PRIVATE);
        assertThat(boards.isVisible(post.getId(), author)).isTrue();
        assertThat(boards.isVisible(post.getId(), reader)).isFalse();
        assertThat(boards.sharedPreviews(ids, reader)).isEmpty();
        em.persist(Follow.builder().follower(reader).following(author).build());
        assertThat(boards.isVisible(post.getId(), reader)).isTrue();
        assertThat(boards.sharedPreviews(ids, reader)).hasSize(1);
        assertThat(boards.sharedPreviews(java.util.List.of(-1L), reader)).isEmpty();
    }

    @Test
    void privateBookmarksFollowCurrentPostPermissionsAndAreRemovedWithThePost() {
        Member author = member("author@example.test", "01011112222");
        Member reader = member("reader@example.test", "01011113333");
        Member other = member("other@example.test", "01011114444");
        Board board = em.persist(Board.builder().content("저장할 글").member(author).build());
        bookmarks.save(reader, board);
        bookmarks.save(reader, board);
        assertThat(bookmarks.list(reader, 0).getContent()).extracting(BoardBookmarkDto::boardId).containsExactly(board.getId());
        assertThat(bookmarks.list(other, 0).getContent()).isEmpty();

        board.changeVisibility(CommonVisibility.PRIVATE);
        assertThat(bookmarks.list(reader, 0).getTotalElements()).isZero();
        em.persist(Follow.builder().follower(reader).following(author).build());
        assertThat(bookmarks.list(reader, 0).getContent()).hasSize(1);

        em.remove(board);
        em.flush();
        em.clear();
        assertThat(bookmarks.contains(reader, board.getId())).isFalse();
    }

    @Test
    void bookmarkPagesShowOnlyTheFirstImageAndIncludePostsWithoutImages() {
        Member author = member("author@example.test", "01011112222");
        Member reader = member("reader@example.test", "01011113333");
        Board textOnly = em.persist(Board.builder().content("사진이 없는 글").member(author).build());
        bookmarks.save(reader, textOnly);
        for (int index = 0; index < 19; index++) {
            Board board = em.persist(Board.builder().content("저장한 글 " + index).member(author).build());
            bookmarks.save(reader, board);
        }
        Board withImages = em.persist(Board.builder().content("사진이 있는 글").member(author).build());
        em.persist(BoardImg.builder().board(withImages).imgSrc("/img/first-photo.webp").build());
        em.persist(BoardImg.builder().board(withImages).imgSrc("/img/second-photo.webp").build());
        bookmarks.save(reader, withImages);
        em.flush();
        em.clear();

        var firstPage = bookmarks.list(reader, 0);
        assertThat(firstPage.getTotalElements()).isEqualTo(21);
        assertThat(firstPage.getContent()).hasSize(20);
        assertThat(firstPage.getContent().get(0).boardId()).isEqualTo(withImages.getId());
        assertThat(firstPage.getContent().get(0).thumbnailUrl()).isEqualTo("/img/first-photo.webp");
        assertThat(bookmarks.list(reader, 1).getContent()).singleElement().satisfies(bookmark -> {
            assertThat(bookmark.boardId()).isEqualTo(textOnly.getId());
            assertThat(bookmark.thumbnailUrl()).isNull();
        });
    }

    private Member member(String email, String phone) {
        return em.persist(Member.builder().email(email).name("회원").pwd("test").phone(phone).birth("2000-01-01")
                .profile("profile.png").role(Role.USER).build());
    }
}
