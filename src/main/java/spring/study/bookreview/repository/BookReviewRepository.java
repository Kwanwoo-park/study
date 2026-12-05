package spring.study.bookreview.repository;

import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import spring.study.bookreview.entity.BookReview;
import spring.study.common.search.KeyboardSearch.LikePatterns;
import spring.study.member.entity.Member;

@Repository
public interface BookReviewRepository extends JpaRepository<BookReview, Long> {
    @Transactional(readOnly = true)
    @Query("""
            select r from book_review r
            where lower(r.reviewTitle) like :#{#patterns.original()} escape '!'
               or lower(r.reviewTitle) like :#{#patterns.english()} escape '!'
               or lower(r.reviewTitle) like :#{#patterns.korean()} escape '!'
               or lower(r.bookTitle) like :#{#patterns.original()} escape '!'
               or lower(r.bookTitle) like :#{#patterns.english()} escape '!'
               or lower(r.bookTitle) like :#{#patterns.korean()} escape '!'
               or lower(r.bookAuthor) like :#{#patterns.original()} escape '!'
               or lower(r.bookAuthor) like :#{#patterns.english()} escape '!'
               or lower(r.bookAuthor) like :#{#patterns.korean()} escape '!'
            """)
    Page<BookReview> search(@Param("patterns") LikePatterns patterns, Pageable pageable);

    @Transactional
    void deleteByAuthor(Member author);
}
