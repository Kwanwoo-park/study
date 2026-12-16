package spring.study.playground.component;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.EmbeddedDatabaseConnection;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import spring.study.chat.entity.ChatMessage;
import spring.study.common.component.ModerationPolicy;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.member.repository.MemberRepository;
import spring.study.playground.entity.AvatarLook;
import spring.study.playground.entity.AvatarProfile;
import spring.study.playground.entity.PlaygroundMessage;
import spring.study.playground.repository.PlaygroundMessageRepository;
import spring.study.playground.service.RooftopHistoryService;
import spring.study.report.dto.ReportRequestDto;
import spring.study.report.entity.ReportReason;
import spring.study.report.facade.ReportFacade;

import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=create-drop", showSql = false)
@AutoConfigureTestDatabase(connection = EmbeddedDatabaseConnection.H2)
@Import(RooftopHistoryService.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class RooftopHistoryTest {
    @Autowired RooftopHistoryService history;
    @Autowired MemberRepository members;
    @Autowired PlaygroundMessageRepository messages;
    Member author;
    Member visitor;

    @BeforeEach
    void joinMembers() {
        author = member("author");
        visitor = member("visitor");
    }

    @AfterEach
    void leaveMembers() {
        members.deleteById(author.getId());
        members.deleteById(visitor.getId());
        assertThat(messages.count()).isZero();
    }

    @Test
    void olderPagesStayInOrderWhileNewMessagesArrive() {
        assertThat(history.page(visitor.getId(), null).lines()).isEmpty();
        var rows = messages.saveAll(IntStream.rangeClosed(1, 205)
                .mapToObj(i -> new PlaygroundMessage(author, "옥상 주민", "인사 " + i)).toList());
        var latest = history.page(visitor.getId(), null);
        assertPage(latest, 106, 205);
        assertThat(latest.nextBefore()).isEqualTo(latest.lines().get(0).id());

        history.save(visitor, "바람", "새 메시지");
        messages.deleteById(rows.get(105).getId()); // The cursor row can disappear between requests.
        var older = history.page(visitor.getId(), latest.nextBefore());
        assertPage(older, 6, 105);
        var oldest = history.page(visitor.getId(), older.nextBefore());
        assertPage(oldest, 1, 5);
        assertThat(oldest.nextBefore()).isNull();

        var exact = history.page(visitor.getId(), rows.get(100).getId().toString());
        assertPage(exact, 1, 100);
        assertThat(exact.nextBefore()).isNull();
        assertThatThrownBy(() -> history.page(visitor.getId(), "-1")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void emptyingTheRoomKeepsModeratedTextNamesOwnershipAndReports() {
        var room = new RooftopRoom(mock(RooftopJournal.class));
        var moderator = mock(ModerationPolicy.class);
        var reports = mock(ReportFacade.class);
        var chat = new RooftopChat(room, history, moderator, reports);
        room.enter("old", author.getId(), "옥상 주민", AvatarProfile.DEFAULT);
        when(moderator.validate("차단할 말", author)).thenReturn(3);
        when(moderator.validate("가릴 말", author)).thenReturn(1);
        assertThat(chat.say("old", author, "차단할 말")).isFalse();
        assertThat(chat.say("old", author, " 안녕! ")).isTrue();
        room.customize("old", new AvatarProfile(AvatarLook.DEFAULT, "새벽별"));
        assertThat(chat.say("old", author, "가릴 말")).isTrue();
        var sent = room.tick(1000).chat();
        assertThat(sent).extracting(RooftopRoom.Line::text).containsExactly("안녕!", ChatMessage.CENSORED_MESSAGE);
        room.leave("old");

        var newRoom = new RooftopRoom(mock(RooftopJournal.class));
        newRoom.enter("new", visitor.getId(), "바람", AvatarProfile.DEFAULT);
        var received = history.page(visitor.getId(), null);
        assertThat(received.lines()).extracting(RooftopHistoryService.Line::id)
                .containsExactly(sent.get(0).id(), sent.get(1).id());
        assertThat(received.lines()).extracting(RooftopHistoryService.Line::name).containsExactly("옥상 주민", "새벽별");
        assertThat(received.lines()).extracting(RooftopHistoryService.Line::text).containsExactly("안녕!", ChatMessage.CENSORED_MESSAGE);
        assertThat(received.lines()).noneMatch(RooftopHistoryService.Line::mine);
        assertThat(history.page(author.getId(), null).lines()).allMatch(RooftopHistoryService.Line::mine);

        var rejoinedChat = new RooftopChat(newRoom, history, moderator, reports);
        String first = sent.get(0).id();
        assertThatThrownBy(() -> rejoinedChat.report(author, first, "SPAM")).isInstanceOf(IllegalArgumentException.class);
        rejoinedChat.report(visitor, first, "ABUSE");
        var request = ArgumentCaptor.forClass(ReportRequestDto.class);
        verify(reports).create(request.capture(), same(visitor));
        assertThat(request.getValue().getTargetId()).isEqualTo(author.getId().toString());
        assertThat(request.getValue().getSnapshot()).isEqualTo("옥상 주민 · 안녕!");
        assertThat(request.getValue().getReason()).isEqualTo(ReportReason.ABUSE);
    }

    private void assertPage(RooftopHistoryService.Page page, int from, int to) {
        assertThat(page.lines()).extracting(RooftopHistoryService.Line::text)
                .containsExactlyElementsOf(IntStream.rangeClosed(from, to).mapToObj(i -> "인사 " + i).toList());
    }

    private Member member(String name) {
        return members.save(Member.builder().name(name).role(Role.USER).email(name + "@example.test").pwd("test")
                .phone(name).birth("2000-01-01").profile("test.png").build());
    }
}
