package spring.study.playground.component;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import spring.study.common.component.ModerationPolicy;
import spring.study.common.entity.CommonVisibility;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.playground.entity.AvatarLook;
import spring.study.report.dto.ReportRequestDto;
import spring.study.report.entity.ReportReason;
import spring.study.report.facade.ReportFacade;

import java.util.ArrayList;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class RooftopRoomTest {
    final RooftopRoom room = new RooftopRoom();

    @Test
    void roomCapacityCountsPeopleAndLeavingFreesTheSlot() {
        var first = room.enter("first", 1, "첫 회원", AvatarLook.DEFAULT);
        assertThat(first.self()).isNotEqualTo("first");
        assertThatThrownBy(() -> room.enter("tab", 1, "첫 회원", AvatarLook.DEFAULT))
                .isInstanceOfSatisfying(RooftopRoom.AdmissionDenied.class, error -> assertThat(error.code).isEqualTo(4009));
        for (int i = 2; i <= 8; i++) room.enter("s" + i, i, "주민", AvatarLook.DEFAULT);
        assertThat(room.size()).isEqualTo(8);
        assertThatThrownBy(() -> room.enter("extra", 9, "주민", AvatarLook.DEFAULT))
                .isInstanceOfSatisfying(RooftopRoom.AdmissionDenied.class, error -> assertThat(error.code).isEqualTo(4008));
        room.leave("first");
        assertThat(room.enter("extra", 9, "주민", AvatarLook.DEFAULT).state().players()).hasSize(8);
    }

    @Test
    void movementIsBoundedByTimeAndObstaclesAndStopsAfterLosingInput() {
        var initial = room.enter("a", 1, "민트", AvatarLook.DEFAULT).state().players().get(0);
        long time = 1000;
        room.tick(time);
        room.move("a", 1, 1, time);
        var moved = room.tick(time + 100).players().get(0);
        assertThat(Math.hypot(moved.x() - initial.x(), moved.z() - initial.z())).isCloseTo(.44, within(.0001));
        var stopped = room.tick(time + 800).players().get(0);
        assertThat(stopped.walking()).isFalse();
        assertThat(stopped.x()).isEqualTo(moved.x());
        assertThat(room.tick(time + 900)).isNull();
        for (int i = 1; i < 120; i++) {
            time = 2000 + i * 100;
            room.move("a", 0, -1, time);
            var frame = room.tick(time);
            if (frame != null) assertThat(RooftopMap.GARDEN.walkable(frame.players().get(0).x(), frame.players().get(0).z())).isTrue();
        }
    }

    @Test
    void aSeatRequiresBeingNearbyAndMovementStandsThePlayerUp() {
        room.enter("a", 1, "주민", AvatarLook.DEFAULT);
        assertThatThrownBy(() -> room.sit("a")).isInstanceOf(IllegalArgumentException.class);
        long now = 1000;
        room.tick(now);
        for (int i = 0; i < 14; i++) {
            room.move("a", i < 9 ? 0 : 1, i < 9 ? 1 : 0, now);
            now += 100;
            room.tick(now);
        }
        room.sit("a");
        assertThat(room.tick(now + 100).players().get(0).seated()).isTrue();
        room.move("a", 0, 1, now + 100);
        assertThat(room.tick(now + 200).players().get(0).seated()).isFalse();
    }

    @Test
    void moderationAndReportsUseTheStoredAuthorAndRecentMessage() {
        var moderator = mock(ModerationPolicy.class);
        var reports = mock(ReportFacade.class);
        var chat = new RooftopChat(room, moderator, reports);
        Member author = Member.builder().id(41L).role(Role.USER).email("author@example.test").name("구름").build();
        Member reporter = Member.builder().id(42L).role(Role.USER).build();
        room.enter("a", 41, "구름", AvatarLook.DEFAULT);
        room.enter("b", 42, "바람", AvatarLook.DEFAULT);
        when(moderator.validate("차단할 말", author)).thenReturn(3);
        assertThat(chat.say("a", author, "차단할 말")).isFalse();
        assertThat(chat.say("a", author, "안녕!")).isTrue();
        var line = room.tick(1000).chat().get(0);
        assertThatThrownBy(() -> chat.report("a", author, line.id(), "SPAM")).isInstanceOf(IllegalArgumentException.class);
        chat.report("b", reporter, line.id(), "ABUSE");
        var request = ArgumentCaptor.forClass(ReportRequestDto.class);
        verify(reports).create(request.capture(), same(reporter));
        assertThat(request.getValue().getTargetId()).isEqualTo("41");
        assertThat(request.getValue().getSnapshot()).isEqualTo("구름 · 안녕!");
        assertThat(request.getValue().getReason()).isEqualTo(ReportReason.ABUSE);
        for (int i = 0; i < 31; i++) room.say("a", "메시지 " + i);
        assertThat(room.tick(1100).chat()).hasSize(30);
        assertThatThrownBy(() -> room.reported("b", line.id())).isInstanceOf(IllegalArgumentException.class);
        room.leave("a");
        room.leave("b");
        assertThat(room.enter("c", 43, "모래", AvatarLook.DEFAULT).state().chat()).isEmpty();
    }

    @Test
    void privateProfilesAndNamesContainingEmailNeverUseTheEmailAsALabel() {
        Member member = Member.builder().id(1L).email("private@example.test").name("이름").role(Role.USER).build();
        member.setVisibility(CommonVisibility.PRIVATE);
        assertThat(RooftopAccess.publicName(member)).isEqualTo("옥상 주민");
        member.setVisibility(CommonVisibility.PUBLIC);
        member.setName(member.getEmail());
        assertThat(RooftopAccess.publicName(member)).isEqualTo("옥상 주민");
        member.setName("");
        assertThat(RooftopAccess.publicName(member)).isEqualTo("옥상 주민");
    }

    @Test
    void lightGameSharesOneSequenceAndOnlyAcceptsStepsAfterTheDemonstration() {
        var lights = new RooftopLights();
        lights.start(1000);
        var pattern = new ArrayList<Integer>();
        for (int i = 0; i < 3; i++) {
            lights.advance(1600 + i * 850);
            pattern.add(lights.view().lit());
            lights.step(0, 1600 + i * 850);
        }
        assertThat(lights.view().progress()).isZero();
        lights.advance(4150);
        for (int pad : pattern) lights.step(pad, 4300);
        assertThat(lights.view().phase()).isEqualTo("won");
        lights.start(5000);
        assertThat(lights.view().length()).isEqualTo(4);
    }
}
