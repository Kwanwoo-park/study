package spring.study.memo.repository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.EmbeddedDatabaseConnection;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import spring.study.memo.dto.MemoRequestDto;
import spring.study.memo.dto.MemoResponseDto;
import spring.study.memo.dto.MemoDraft;
import java.time.LocalDateTime;
import spring.study.memo.dto.MemoSummaryDto;
import spring.study.memo.dto.MemoPageDto;
import spring.study.memo.entity.MemoColor;
import spring.study.memo.service.MemoService;
import spring.study.common.exception.BusinessStateException;
import spring.study.common.exception.ResourceNotFoundException;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.member.repository.MemberRepository;

import static org.assertj.core.api.Assertions.*;

@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=create-drop")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.ANY, connection = EmbeddedDatabaseConnection.H2)
@Import(MemoService.class)
class MemoPersistenceTest {
    @Autowired MemoService service;
    @Autowired MemoRepository memos;
    @Autowired MemberRepository members;
    @Autowired TestEntityManager entityManager;
    @Autowired MemoDraftCleanupRepository cleanup;

    @Test
    void withdrawalQueuesOnlyTheOwnersRedisKeysAndDeletesTheirMemos() {
        Member owner = member("owner");
        var memo = service.create(request("remove", "private", false, null), owner);
        var other = service.create(request("keep", "private", false, null), member("other"));
        service.deleteByMember(owner);
        entityManager.flush();
        entityManager.clear();
        assertThat(memos.existsById(memo.id())).isFalse();
        assertThat(memos.existsById(other.id())).isTrue();
        assertThat(cleanup.findById(memo.id()).orElseThrow().getOwnerId()).isEqualTo(owner.getId());
        assertThat(cleanup.existsById(other.id())).isFalse();
    }

    @Test
    void searchesTitleAndBodyLiterallyAndKeepsEveryResultOwnerScoped() {
        Member owner = member("owner");
        Member other = member("other");
        service.create(request("Release checklist", "준비", false, null), owner);
        service.create(request("비용", "부하 100%_완료!", true, null), owner);
        service.create(request("private", "Release checklist 100%_완료!", true, null), other);

        assertThat(service.list(owner, "release", false, null, 0).content()).extracting(MemoSummaryDto::title).containsExactly("Release checklist");
        assertThat(service.list(owner, "%_", false, null, 0).content()).extracting(MemoSummaryDto::title).containsExactly("비용");
        assertThat(service.list(owner, "", true, null, 0).content()).extracting(MemoSummaryDto::title).containsExactly("비용");
        assertThat(service.list(owner, "", false, null, 0).content()).extracting(MemoSummaryDto::title).containsExactly("비용", "Release checklist");
        assertThat(service.list(owner, "", false, null, 0).totalCount()).isEqualTo(2);
    }

    @Test
    void otherMembersCannotReadPersistOrDeleteAMemoByGuessingItsId() {
        Member owner = member("owner");
        Member other = member("other");
        MemoResponseDto memo = service.create(request("비공개", "원본", false, null), owner);

        assertThatThrownBy(() -> service.find(memo.id(), other)).isInstanceOf(ResourceNotFoundException.class);
        MemoDraft foreign = new MemoDraft(memo, other.getId(), memo.version(), 1, 1, 0, 0, false, false, "operation");
        assertThat(service.persist(foreign)).isFalse();
        service.deleteStored(memo.id(), other.getId());
        assertThat(memos.findById(memo.id()).orElseThrow().getContent()).isEqualTo("원본");
    }

    @Test
    void queuedSnapshotsRespectDbVersionsAndRetriesAreIdempotent() {
        Member owner = member("owner");
        MemoResponseDto created = service.create(request("처음", "원본", false, null), owner);
        entityManager.clear();
        MemoResponseDto original = service.find(created.id(), owner);
        MemoResponseDto snapshot = new MemoResponseDto(original.id(), "지연 저장", "최신 Redis 본문", MemoColor.MINT, true,
                original.version() + 3, original.createdAt(), LocalDateTime.now().withNano(0));
        MemoDraft draft = new MemoDraft(snapshot, owner.getId(), original.version(), 1, 1, 0, 0, false, false, "operation");
        assertThat(service.persist(draft)).isTrue();
        assertThat(service.persist(draft)).isTrue();
        assertThat(service.find(original.id(), owner)).isEqualTo(snapshot);
        var versions = service.history(original.id(), owner);
        assertThat(versions).hasSize(1);
        assertThat(versions.get(0).content()).isEqualTo("원본");
        assertThatThrownBy(() -> service.history(original.id(), member("outsider")))
                .isInstanceOf(ResourceNotFoundException.class);
        MemoDraft stale = new MemoDraft(original, owner.getId(), original.version(), 1, 1, 0, 0, false, false, "operation");
        assertThatThrownBy(() -> service.persist(stale)).isInstanceOf(BusinessStateException.class);
    }

    @Test
    void recoveryKeepsTheTenMostRecentSavedBodies() {
        Member owner = member("history-owner");
        var memo = service.create(request("기록", "0", false, null), owner);
        for (int n = 1; n <= 12; n++) {
            var next = new MemoResponseDto(memo.id(), "기록", Integer.toString(n), memo.color(), false,
                    memo.version() + 1, memo.createdAt(), LocalDateTime.now().withNano(0));
            var draft = new MemoDraft(next, owner.getId(), memo.version(), 1, 1, 0, 0, false, false, "op-" + n);
            assertThat(service.persist(draft)).isTrue();
            memo = next;
        }
        assertThat(service.history(memo.id(), owner)).extracting(entry -> entry.content())
                .containsExactly("11", "10", "9", "8", "7", "6", "5", "4", "3", "2");
        assertThat(memos.revisionIds(memo.id(), org.springframework.data.domain.PageRequest.of(0, 20))).hasSize(10);
    }

    @Test
    void colorCombinesWithSearchAndPinnedFiltersBeforePagingAndCounting() {
        Member owner = member("owner");
        Member other = member("other");
        service.create(request("색상 검색", "다른 색상", true, null), owner);
        service.create(new MemoRequestDto("색상 검색", "다른 회원", MemoColor.MINT, true, null), other);
        MemoResponseDto pinned = service.create(new MemoRequestDto("색상 검색", "민트 본문", MemoColor.MINT, true, null), owner);
        for (int index = 0; index < 19; index++) {
            service.create(new MemoRequestDto("민트 " + index, "본문", MemoColor.MINT, false, null), owner);
        }

        MemoPageDto first = service.list(owner, "", false, MemoColor.MINT, 0);
        MemoPageDto second = service.list(owner, "", false, MemoColor.MINT, 1);
        assertThat(first.content()).hasSize(18).extracting(MemoSummaryDto::color).containsOnly(MemoColor.MINT);
        assertThat(second.content()).hasSize(2).doesNotContainAnyElementsOf(first.content());
        assertThat(first.matchedCount()).isEqualTo(20);
        assertThat(first.totalPages()).isEqualTo(2);
        assertThat(first.totalCount()).isEqualTo(21);
        assertThat(service.list(owner, "색상 검색", true, MemoColor.MINT, 0).content())
                .extracting(MemoSummaryDto::id).containsExactly(pinned.id());
        assertThat(service.list(owner, "", false, MemoColor.ROSE, 0).content()).isEmpty();
        assertThat(service.list(owner, "", false, null, 0).matchedCount()).isEqualTo(21);
    }

    private Member member(String name) {
        String phone = "010" + String.format("%08d", Integer.toUnsignedLong(name.hashCode()) % 100000000);
        return members.saveAndFlush(Member.builder().email(name + "@example.test").name(name).pwd("test-hash")
                .phone(phone).birth("2000-01-01").profile("profile.png").role(Role.USER).build());
    }

    private MemoRequestDto request(String title, String content, boolean pinned, Long version) {
        return new MemoRequestDto(title, content, MemoColor.LAVENDER, pinned, version);
    }
}
