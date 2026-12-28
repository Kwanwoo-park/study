package spring.study.reply.repository;

import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import spring.study.comment.entity.Comment;
import spring.study.reply.dto.ReplyListItem;
import spring.study.reply.entity.Reply;
import spring.study.member.entity.Member;

import java.util.List;

@Repository
public interface ReplyRepository extends JpaRepository<Reply, Long> {
    @Transactional(readOnly = true)
    List<Reply> findByComment(Comment comment);

    @Query(value = """
            select new spring.study.reply.dto.ReplyListItem(
                r.id, r.reply, author.id, author.email, author.name, author.profile)
            from reply r left join r.member author
            where r.comment = :comment
            order by r.id asc
            """, countQuery = "select count(r) from reply r where r.comment = :comment")
    Page<ReplyListItem> findReplyListByComment(Comment comment, Pageable pageable);

    @Transactional
    void deleteByComment(Comment comment);

    @Transactional
    void deleteByMember(Member member);
}
