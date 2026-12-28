package spring.study.studio.social;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import spring.study.common.service.VisibilityAccessPolicy;
import spring.study.member.entity.Member;
import spring.study.notification.entity.Group;
import spring.study.notification.service.NotificationService;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
@RequiredArgsConstructor
public class MentionListener {
    private static final Pattern TAG = Pattern.compile("(?<![\\p{L}\\p{N}._])@([\\p{L}\\p{N}_-]{1,40})(?![\\p{L}\\p{N}_-])");
    private final NotificationService notifications;
    private final VisibilityAccessPolicy access;
    private final EntityManager em;

    @EventListener
    public void send(Mention event) {
        if (event.text()==null || !event.text().contains("@") || !"LIVE".equals(event.post().getPublication())) return;
        LinkedHashSet<String> names = new LinkedHashSet<>();
        Matcher match = TAG.matcher(event.text());
        while (names.size()<10 && match.find()) names.add(match.group(1));
        for (String name : names) {
            List<Member> found = em.createQuery("from member where name=:name",Member.class)
                    .setParameter("name",name).setMaxResults(2).getResultList();
            if (found.size()!=1) continue;
            Member target = found.get(0);
            if (target.getId().equals(event.sender().getId()) || target.isAccessBlocked() || !access.canViewBoard(event.post(),target)) continue;
            notifications.createNotification(target,event.sender().getName()+"님이 회원님을 언급했어요.",
                    event.reply()==null ? Group.COMMENT : Group.REPLY, event.post().getId().toString(),event.comment(),event.reply());
        }
    }
}
