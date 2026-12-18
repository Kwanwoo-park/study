package spring.study.studio.work;

import jakarta.persistence.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import spring.study.memo.entity.Memo;
import java.time.LocalDateTime;

@Entity
@Table(name="shared_edit",indexes=@Index(columnList="memo_id,id"))
public class SharedEdit {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) Long id;
    @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="memo_id")
    @OnDelete(action=OnDeleteAction.CASCADE) Memo memo;
    String editor;
    String title;
    @Column(columnDefinition="longtext") String content;
    String afterTitle;
    @Column(columnDefinition="longtext") String afterContent;
    LocalDateTime savedAt;
}
