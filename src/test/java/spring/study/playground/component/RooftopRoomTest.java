package spring.study.playground.component;

import org.junit.jupiter.api.Test;
import spring.study.common.component.ModerationPolicy;
import spring.study.common.entity.CommonVisibility;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.playground.entity.AvatarLook;
import spring.study.playground.entity.AvatarPosition;
import spring.study.playground.entity.AvatarProfile;
import spring.study.playground.service.RooftopHistoryService;
import spring.study.report.facade.ReportFacade;

import java.util.ArrayList;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class RooftopRoomTest {
    final RooftopRoom room = new RooftopRoom(mock(RooftopJournal.class));

    @Test void sharedGesturesExpireAndDoNotChangeSeatOwnership() {
        room.enter("guest",1,"방문자",AvatarProfile.DEFAULT);
        for(String action:java.util.List.of("wave","clap","sit","dance")) {
            room.gesture("guest",action,1000);
            var pose=room.tick(1100).players().get(0);
            assertThat(pose.gesture()).isEqualTo(action);
            assertThat(pose.seated()).isFalse();
            assertThat(room.tick(5000).players().get(0).gesture()).isNull();
        }
    }

    @Test
    void voiceRoutesRequireCurrentEnrollments() {
        String first = room.enter("a", 1, "민트", AvatarProfile.DEFAULT).self();
        String second = room.enter("b", 2, "바람", AvatarProfile.DEFAULT).self();
        room.enter("observer", 3, "구름", AvatarProfile.DEFAULT);
        room.joinVoice("a", 1);
        assertThat(room.voiceRoute("a", 1, second + ".1")).isNull();
        room.joinVoice("b", 1);
        assertThat(room.tick(100).players()).extracting(RooftopRoom.Pose::voiceId)
                .containsExactly(first + ".1", second + ".1", null);
        assertThat(room.voiceRoute("observer", 1, second + ".1")).isNull();
        assertThat(room.voiceRoute("a", 1, first + ".1")).isNull();
        assertThat(room.voiceRoute("a", 1, second + ".1"))
                .isEqualTo(new RooftopRoom.VoiceRoute("b", first + ".1"));

        room.leaveVoice("b", 1);
        room.joinVoice("b", 1);
        assertThat(room.voiceRoute("b", 1, first + ".1")).isNull();
        room.joinVoice("b", 2);
        room.leaveVoice("b", 1);
        assertThat(room.voiceRoute("a", 1, second + ".1")).isNull();
        assertThat(room.voiceRoute("b", 1, first + ".1")).isNull();
        assertThat(room.voiceRoute("b", 2, first + ".1")).isNotNull();
        room.leave("b");
        room.enter("b-again", 2, "바람", AvatarProfile.DEFAULT);
        room.joinVoice("b-again", 1);
        assertThat(room.voiceRoute("a", 1, second + ".2")).isNull();
    }

    @Test
    void roomCapacityCountsPeopleAndLeavingFreesTheSlot() {
        var first = room.enter("first", 1, "첫 회원", AvatarProfile.DEFAULT);
        assertThat(first.self()).isNotEqualTo("first");
        assertThatThrownBy(() -> room.enter("tab", 1, "첫 회원", AvatarProfile.DEFAULT))
                .isInstanceOfSatisfying(RooftopRoom.AdmissionDenied.class, error -> assertThat(error.code).isEqualTo(4009));
        for (int i = 2; i <= 8; i++) room.enter("s" + i, i, "주민", AvatarProfile.DEFAULT);
        assertThat(room.size()).isEqualTo(8);
        assertThatThrownBy(() -> room.enter("extra", 9, "주민", AvatarProfile.DEFAULT))
                .isInstanceOfSatisfying(RooftopRoom.AdmissionDenied.class, error -> assertThat(error.code).isEqualTo(4008));
        room.leave("first");
        assertThat(room.enter("extra", 9, "주민", AvatarProfile.DEFAULT).state().players()).hasSize(8);
    }

    @Test
    void movementHonorsTimeObstaclesAndInputLoss() {
        var initial = room.enter("a", 1, "민트", AvatarProfile.DEFAULT).state().players().get(0);
        long time = 1000;
        room.tick(time);
        room.move("a", 1, 1, time);
        var moved = room.tick(time + 100).players().get(0);
        assertThat(Math.hypot(moved.x() - initial.x(), moved.z() - initial.z())).isCloseTo(.44, within(.0001));
        var stopped = room.tick(time + 1300).players().get(0);
        assertThat(stopped.walking()).isFalse();
        assertThat(stopped.x()).isEqualTo(moved.x());
        assertThat(room.tick(time + 1400)).isNull();
        for (int i = 1; i < 120; i++) {
            time = 2500 + i * 100;
            room.move("a", 0, -1, time);
            var frame = room.tick(time);
            if (frame != null) assertThat(RooftopMap.GARDEN.walkable(frame.players().get(0).x(), frame.players().get(0).z())).isTrue();
        }
    }

    @Test
    void restoresFreeBenchOrNearbyStandingSpot() {
        var bench = RooftopMap.GARDEN.benches().get(0);
        var saved = new AvatarProfile(AvatarLook.DEFAULT, null, new AvatarPosition(bench.x(), bench.z(), 0.0));
        var first = room.enter("a", 1, "주민", saved).state().players().get(0);
        assertThat(first.seated()).isTrue();
        assertThat(first.x()).isEqualTo(bench.x());
        assertThat(first.z()).isEqualTo(bench.z());
        var second = room.enter("b", 2, "주민", saved).state().players().get(1);
        assertThat(second.seated()).isFalse();
        assertThat(second.x()).isEqualTo(bench.x());
        assertThat(second.z()).isCloseTo(bench.z(), within(1.0));
        assertThat(RooftopMap.GARDEN.walkable(second.x(), second.z())).isTrue();
        room.leave("a");
        room.sit("b");
        assertThat(room.tick(1000).players().get(0).seated()).isTrue();
    }

    @Test
    void invalidOrBlockedSpawnDefaultsToEntrance() {
        var lift = RooftopMap.GARDEN.lift();
        var positions = new AvatarPosition[]{null, new AvatarPosition(null, 0.0, 1.0),
                new AvatarPosition(Double.NaN, 0.0, 1.0), new AvatarPosition(0.0, 0.0, Double.POSITIVE_INFINITY),
                new AvatarPosition(99.0, 0.0, 1.0), new AvatarPosition(lift.x(), lift.z(), 1.0)};
        for (var position : positions) {
            var freshRoom = new RooftopRoom(mock(RooftopJournal.class));
            var profile = new AvatarProfile(AvatarLook.DEFAULT, null, position);
            var pose = freshRoom.enter("a", 1, "주민", profile).state().players().get(0);
            assertThat(pose.x()).isEqualTo(-8.7);
            assertThat(pose.z()).isEqualTo(-2.6);
            assertThat(pose.angle()).isZero();
        }
    }

    @Test
    void sittingNeedsProximityAndMovingStandsUp() {
        room.enter("a", 1, "주민", AvatarProfile.DEFAULT);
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
    void failedSaveNeverGoesLive() {
        var history = mock(RooftopHistoryService.class);
        var chat = new RooftopChat(room, history, mock(ModerationPolicy.class), mock(ReportFacade.class));
        Member author = Member.builder().id(41L).role(Role.USER).build();
        room.enter("a", 41, "구름", AvatarProfile.DEFAULT);
        when(history.save(author, "구름", "안녕!")).thenThrow(new IllegalStateException("save failed"));
        assertThatThrownBy(() -> chat.say("a", author, "안녕!")).hasMessage("save failed");
        assertThat(room.tick(1000).chat()).isNull();
        room.leave("a");
        assertThatThrownBy(() -> chat.say("a", author, "다시")).isInstanceOf(IllegalStateException.class);
        verify(history).save(author, "구름", "안녕!");
        verifyNoMoreInteractions(history);
    }

    @Test
    void renamingPreservesPastChatAndAuthor() {
        var join = room.enter("a", 41, "구름", AvatarProfile.DEFAULT);
        room.enter("b", 42, "바람", AvatarProfile.DEFAULT);
        var first = room.speaker("a", 41);
        room.publish(new RooftopRoom.Line("1", first.id(), first.name(), "첫 인사"));
        room.customize("a", new AvatarProfile(AvatarLook.DEFAULT, "새벽별"));
        room.updateDefaultName("a", "옥상 주민");
        var second = room.speaker("a", 41);
        room.publish(new RooftopRoom.Line("2", second.id(), second.name(), "두 번째 인사"));
        var frame = room.tick(1000);
        assertThat(frame.players().get(0).id()).isEqualTo(join.self());
        assertThat(frame.players()).extracting(RooftopRoom.Pose::name).containsExactly("새벽별", "바람");
        assertThat(frame.chat()).extracting(RooftopRoom.Line::name).containsExactly("구름", "새벽별");
        assertThat(room.tick(1050)).isNull();
        room.customize("a", AvatarProfile.DEFAULT);
        assertThat(room.tick(1100).players().get(0).name()).isEqualTo("옥상 주민");
        room.updateDefaultName("a", "공개 이름");
        assertThat(room.tick(1200).players().get(0).name()).isEqualTo("공개 이름");
    }

    @Test
    void privateOrEmailNamesHideEmailInLabels() {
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
    void sharedLightSequenceAcceptsStepsAfterDemo() {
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
