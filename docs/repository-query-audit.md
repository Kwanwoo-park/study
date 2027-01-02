# Repository 쿼리 점검

2026-11-04 기준 모든 도메인의 `repository` 패키지에 있는 Java 파일 36개를 확인했다.
직접 작성한 JPQL 37개 중 16개를 기본 CRUD 또는 메서드 이름 기반 쿼리로 전환했다.
초기 점검에서 나머지 21개는 집계·접근 제어·벌크 처리 등의 이유로 유지했다.
아래에는 이후 주요 조회 변경도 기록한다.

## 2026-12-28 목록 조회와 응답 범위

아래 수치는 H2 회귀 테스트에서 Hibernate 통계로 확인한 SQL 횟수다. 운영 MySQL의 응답 시간을 측정한 결과는 아니다. 페이지가 가득 차면 전체 건수를 세는 쿼리가 추가될 수 있다.

| 테스트에서 조회한 범위 | SQL 횟수 | 조회 방식 |
| --- | ---: | --- |
| 본인 계좌 3개 | 1회 | 이자와 자동이체 설정을 함께 조회 |
| 거래 내역 3건 | 2회 | 계좌 소유자 확인 후 거래 목록만 조회 |
| 서로 다른 작성자의 답글 3건 | 2회 | 게시글 접근 확인 후 작성자 표시 정보와 답글을 함께 조회 |
| 알림의 마지막 일부 페이지와 그룹별 목록 | 합계 2회 | 회원 엔티티를 읽지 않고 알림 항목만 조회 |
| 일기 1건의 목록과 제목 검색 | 합계 2회 | 본문을 제외한 목록 필드만 조회 |
| 채팅 첨부 후보 6건의 열람 가능 여부 | 1회 | 메시지 ID를 모아 삭제·숨김 조건을 일괄 적용 |

이체 대상에는 입금 가능한 계좌의 번호·이름·종류만 표시한다. 거래 후 잔액은 그 잔액이 기록된 계좌의 소유자에게만 반환한다. 예를 들어 이체를 받은 사람의 내역에는 보낸 사람의 잔액이 포함되지 않는다.

## 2026-12-25 채팅 기록과 회원 검색

채팅 기록은 `ChatMessageRepository`에서 같은 방과 개인별 숨김 조건을 적용한다. 이전 기록과 재접속 복구 모두 메시지와 발신자 표시 정보를 함께 읽으며 메시지마다 채팅방 정보를 반복하지 않는다. 읽음 위치 뒤에 메시지가 있는지만 확인할 때는 `existsVisibleAfter`를 사용한다.

`ChatMessageImgService.imagesByMessage`는 응답에 들어갈 이미지 메시지의 ID만 모아 한 번에 조회한다. 첨부는 사진 ID 오름차순으로 묶고, 사진이 사라진 메시지의 키에는 빈 목록을 둔다. 텍스트와 전체 삭제된 사진만 있는 페이지는 첨부를 조회하지 않는다.

`ChatRecoveryPersistenceTest`의 H2 사례에서 두 발신자의 이미지 메시지 세 건을 읽고 첨부를 구성하는 SQL은 7회에서 2회로 줄었다. 이 수치에는 채팅방 입장 권한 확인과 읽음 위치 조회가 포함되지 않는다.

회원 이름 검색은 `MemberRepository.searchVisibleByName`에서 공개 회원, 본인, 내가 팔로우한 회원만 선택한다. 한글·영문 자판 변환 검색도 같은 조건을 사용한다. 프로필의 게시글 수와 실제 목록은 `VisibilityAccessPolicy.boardScope`로 공개 범위를 결정한다.

`GET /api/member/search`는 `MemberSearchResponseDto`에 필요한 `id`, `name`, `profile`만 조회한다. 웹은 `/member/search/detail?id=...`로 프로필에 연결한다. `MobileDirectoryTest`는 이메일·전화번호·생년월일 등 다른 필드가 응답에 추가되지 않도록 JSON을 엄격히 비교한다.

검색어는 최대 255자다. 공개 범위와 이름 조건을 적용한 뒤 회원 ID 내림차순으로 한 번에 최대 20명을 반환한다. 같은 검색어의 다음 페이지는 응답의 `nextBeforeId`를 요청의 `beforeId`로 전달한다. 다음 페이지가 없으면 `nextBeforeId`는 `null`이다. 빈 검색어에는 빈 목록을 반환한다.

## 커서와 마지막 페이지

관리자 이벤트 로그, Kafka 실패 이력, 채팅방 사진은 `Slice`에 실제 응답 크기를 지정한다. 다음 행이 있으면 `PageView.nextBeforeId`가 응답 마지막 항목의 ID를 반환한다. 다음 요청은 이 ID보다 작은 행부터 읽는다.

알림은 미확인 항목을 기간과 관계없이 먼저 조회하고 읽은 항목에만 기간을 적용한다. 기간을 늘려 이어 볼 때도 마지막 항목의 조회 당시 읽음 상태, 시각, ID를 유지한다. 옥상 대화는 조회 결과를 시간순으로 뒤집어 표시하므로 다음 페이지가 있으면 화면 첫 항목의 ID를 사용한다.

## 채팅방 목록 일괄 조회

웹과 모바일의 일반 회원 목록은 `ChatRoomMemberService.directory`를 함께 사용한다. 방이 없으면 목록 조회 한 번으로 끝난다. 방이 있으면 참여 중인 방, 상대방 목록, 방별 안 읽은 수를 각각 한 번씩 조회한다. 안 읽은 수에서 본인이 보낸 메시지와 숨기거나 삭제한 메시지를 빼고 각 방의 마지막 읽은 시각을 적용한다.

`ChatRecoveryPersistenceTest`는 여러 방과 다른 회원의 방이 섞인 데이터에서 조회 결과와 SQL 실행 횟수를 확인한다. `StandalonePageViewTest`는 참여자 수에 따른 목록 표시를 검사한다.

## 전환한 조회

| Repository | 변경 내용 |
| --- | --- |
| AccountRepository | 적금 납입 대상 조회, 출금 계좌를 사용하는 적금 존재 여부, 만기 도래 계좌 조회를 연관 속성 경로 기반 메서드로 전환 |
| SavingAutoTransferRepository | 적금 계좌 번호가 기본 키이므로 `findById`로 납입 설정을 읽어 출금 계좌 번호 확인 |
| AccountTransactionRepository | ID 기반 파생 조회 + `@Lock` + `@EntityGraph`로 전환, 입금/출금 계좌가 한쪽만 있는 거래도 유지 |
| ReportRepository | ID와 신고자 존재 조건 기반 파생 조회 + `@Lock` + 신고자 `@EntityGraph`로 전환 |
| NotificationRepository | 읽음 처리용 ID 조회의 잠금을 유지하고, 회원별·그룹별 최신순 목록도 `updateTime` 기준 파생 조회로 전환 |
| ChatRoomMemberRepository | 방 조건·회원 이름/ID 순 정렬을 파생 조회로 전환하고 회원 `@EntityGraph` 유지 |
| KafkaDeadLetterRepository | 재처리 상태·재시도 시각·ID 순 정렬·배치 크기·잠금을 파생 조회로 처리 |
| KafkaOutboxEventRepository | 발행 대상 배치 조회를 파생 조회로 전환, 최소 생성 시각 집계는 생성 시각만 읽는 정렬된 첫 행 조회로 전환 |
| IntegrationEventLogRepository | 보관 기한이 지난 로그의 ID를 시간/ID 순으로 제한 조회 |
| RefreshTokenRepository | 회원 ID만 조회하는 `findDistinctBy` 프로젝션 사용 |
| MemberRepository | 후보 회원 중 미접속 또는 기준 시각 이전 접속 회원의 ID를 파생 조회로 확인 |
| FavoriteRepository | 회원과 게시글 ID 목록 조건의 파생 조회로 좋아요한 게시글 ID만 반환 |

계좌 번호·회원 ID·게시글 ID·생성 시각처럼 일부 컬럼만 필요했던 조회는 최상위 `record`
프로젝션으로 구성해 엔티티 전체를 읽지 않는다. 서비스의 기존 반환형과 외부 API는 유지한다.
잠금 조회는 단순 `findById`로 바꿔 잠금을 없애지 않고, 파생 조회에도 `@Lock`을 적용한다.

Spring Data 파생 쿼리에서는 `AND`가 `OR`보다 먼저 묶이므로 다음 두 조회의 조건은 양쪽에 반복한다.

- Outbox: `(미폐기 AND 재시도 시각 없음) OR (미폐기 AND 재시도 시각 도달)`
- 휴면 회원: `(후보 ID AND 접속 기록 없음) OR (후보 ID AND 마지막 접속 <= 기준 시각)`

## 유지한 JPQL

| Repository / 메서드 | 개수 | 유지 이유 |
| --- | ---: | --- |
| IntegrationEventLogRepository.search | 1 | 선택적 broker/operation/outcome/커서 조건을 한 번에 처리. 메서드 조합을 늘리거나 전체 조회 후 필터링하지 않고 DB에서 제한 조회 |
| SystemIncidentRepository.acknowledgeAll | 1 | 장애 전체 확인을 단일 벌크 UPDATE로 처리 |
| AppealRepository.detachSanctions | 1 | 다른 엔티티 조건의 서브쿼리를 사용한 벌크 UPDATE |
| ChatMessageRepository.findVisibleByRoom | 1 | 개인별 숨김과 메시지 상태 조건 보존 |
| ChatRoomMemberRepository.roomsOf / otherParticipants / unreadByRoom | 3 | 참여 중인 방에 한해 상대방과 안 읽은 수를 일괄 조회 |
| ChatMessageImgRepository.findVisibleRoomImages | 1 | 연관 매핑이 없는 메시지 ID JOIN, 개인별 숨김 제외, 메시지 상태·검열·커서 조건과 DTO 생성 조회 |
| CommentRepository.countByBoardIds | 1 | 여러 게시글의 댓글 수를 GROUP BY 한 번으로 집계 |
| FavoriteRepository.countByBoardIds | 1 | 여러 게시글의 좋아요 수를 GROUP BY 한 번으로 집계 |
| FollowRepository의 공개 범위 적용 목록/개수 조회 | 4 | 공개·본인·팔로우 관계에 따른 EXISTS 접근 제어를 DB 조회/페이징 전에 적용 |
| ForbiddenRepository.updateStatusInIdList | 1 | 금칙어 상태 일괄 변경을 벌크 UPDATE로 처리 |
| KafkaDeadLetterRepository.findRecent | 1 | 선택적 상태·커서 조건과 DTO 생성자 프로젝션으로 필요한 컬럼과 payload 존재 여부만 조회. payload/key 원문은 조회 결과에서 제외 |
| KafkaDeadLetterRepository.deleteReplayedBefore | 1 | 완료된 실패 이벤트를 단일 벌크 DELETE로 처리. 파생 delete로 바꿔 엔티티를 모두 로딩하지 않음 |
| MemberRepository.updateLastLoginTime | 1 | 회원 전체를 로딩하지 않는 접속 시각 단일 UPDATE |
| NotificationRepository.updateAll / markGroupRead | 2 | `updateTime <= readBefore` 조건으로 대상 알림을 제한하고, 미확인 알림의 읽음 상태와 최초 읽은 시각을 한 번에 갱신 |

단순 UPDATE/DELETE도 파생 조회 후 `save`/`delete` 반복으로 바꾸면 쿼리 수·메모리 사용량,
엔티티 콜백과 영속성 컨텍스트 동작이 달라지므로 기존 벌크 처리를 유지한다.

## 이미 기본 조회를 사용하던 Repository

BoardRepository, BoardImgRepository, AdminFileRepository, MemberSanctionRepository,
CollectionRepository, ChatRoomRepository, ChatMessageHiddenRepository, TodoRepository,
DiaryRepository, DiaryImageRepository, ReplyRepository는 불필요한 JPQL이 없어 그대로 유지했다.

UserServiceRepository, AudioCallStateStore, RedisAudioCallStateStore, KafkaClusterRepository,
EmitterRepository는 Redis·Kafka Admin·메모리 저장소 등 JPA와 다른 저장소 접근이므로
JpaRepository로 변경하지 않았다.

## 검증 기준

H2 실제 조회로 프로젝션, 회원 ID 중복 제거, OR 조건 범위, 날짜 경계, 배치 크기,
잠금 및 EntityGraph의 연관 로딩을 확인한다. 기존 Repository 테스트와 변경한 서비스/호출부
테스트도 함께 실행한다. 운영 DB·Redis·S3 데이터는 변경하지 않는다.

## 2026-11 초기 점검 기록

당시 관련 테스트 93개 통과. 전체 테스트는 488개 중 23개 실패, 1개 건너뜀이다.
전체 실행의 실패에는 인증/알림/채팅 등의 테스트 빈·mock 설정 누락 및 경로/기대값 불일치가
남아 있다. 이 작업에서 해당 기능의 동작을 변경하지는 않았다.

참고: 프로젝트 버전에 맞는 [Spring Data JPA 3.0.4 공식 문서](https://docs.spring.io/spring-data/jpa/docs/3.0.4/reference/html/)
의 query creation, projections, locking 항목을 기준으로 확인했다.
