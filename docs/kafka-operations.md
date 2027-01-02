# Kafka 운영과 실패 복구

관리자 홈의 **Kafka 운영 · 실패 재처리**에서 `/admin/kafka`로 이동합니다. 관리자만 조회·재발행할 수 있으며 재발행 POST에는 CSRF 확인도 적용합니다.

## 전달과 실패 처리

- 기존 채팅 `topic`(key=roomId), 알림 `topic2`(key=memberId) 이름을 유지합니다.
- MySQL outbox → Kafka 발행 시 `kwanwoo-event-id=outbox-{id}` header를 붙여 재발행 사이에도 식별자를 유지합니다.
- Consumer는 일시 오류에 기본 1초 간격 3회 재시도 후 `topic.DLT` / `topic2.DLT`로 옮깁니다. 역직렬화 등 복구 불가능한 오류는 바로 DLT로 보낼 수 있습니다.
- DLT 발행의 broker ACK를 확인해야 원본 처리를 넘깁니다. DLT 발행이 실패하면 원본 메시지를 다시 처리합니다. 정상 객체와 역직렬화에 실패한 원본 byte[] 모두 보관됩니다.
- 채팅은 배치 트랜잭션입니다. 실패 레코드를 안전하게 특정할 수 없는 오류는 **전체 실패 배치**를 재시도·DLT 보관합니다. 일부 레코드의 offset만 먼저 커밋해 나머지를 잃는 방식은 사용하지 않습니다.
- DLT는 별도 소비자 그룹 `{group-id}.dead-letter-store`에서 읽어 `kafka_dead_letter`에 보관합니다. DB 장애 시 포기하지 않고 다시 시도합니다. 원본 topic/partition/offset과 채널에 유일 제약을 두어 중복 보관을 방지합니다.
- 이 테이블에는 재발행에 필요한 원본 본문과 key가 저장됩니다. 관리자 목록은 `KafkaDeadLetterMetadataDto` 생성자 프로젝션으로 필요한 컬럼과 본문 존재 여부만 조회하며, 본문/key/event header 원문은 조회 결과와 API 응답에 포함하지 않습니다. 진단용 `integration_event_log`에는 본문을 저장하지 않습니다.

## 재발행

1. 관리자 요청을 DB에 `REPLAY_PENDING`으로 저장하고 HTTP 202를 반환합니다. 중복 클릭·동시 요청은 행 잠금과 상태 검사로 막습니다.
2. 작업자가 기본 5초마다 요청을 확인해 원래 토픽·key·이벤트 식별자로 다시 발행합니다. 원본 Kafka offset을 임의로 되돌리지 않습니다.
3. broker ACK 이후에만 `REPLAYED`로 표시합니다. 발행 실패는 5초부터 최대 30분 간격으로 재시도하고, 10회 실패하면 `REPLAY_FAILED`로 남겨 다시 요청할 수 있게 합니다.
4. 재발행 후 Consumer가 다시 실패하면 새 source offset을 가진 별도 DLT 기록이 생깁니다. `REPLAYED`는 최종 소비나 사용자 수신 완료가 아닙니다.

재발행은 현재 로그의 끝에 추가되므로 원래 발생 순서가 보존되지 않습니다. 일반적인 재발행은 at-least-once입니다. broker ACK 이후 DB 커밋 직전에 프로세스가 죽으면 동일 이벤트가 다시 발행될 수 있습니다.

발행 완료된 DB 기록은 기본 30일 후 정리합니다. 미처리·재발행 실패 기록은 자동 삭제하지 않습니다. DLT 토픽에는 기본 14일 보관을 적용하므로 DB 아카이브 장애가 이보다 길어지기 전에 복구해야 합니다.

## Outbox 발행 최종 실패 복구

관리자 화면의 **실패 · 재처리 → Outbox 발행 최종 실패**에서 재시도 한도에 도달한 발행 전 실패를 조회합니다. `GET /api/admin/kafka/outbox-failures`는 Outbox ID, 토픽, 등록 시각, 시도 횟수를 한 페이지에 최대 20건 제공합니다.

브로커를 복구한 뒤 **재발행 요청**을 누르면 `POST /api/admin/kafka/outbox-failures/{id}/replay`가 기존 행을 다시 대기열에 넣습니다. 관리자 권한과 CSRF 검사를 적용합니다. HTTP 202는 대기열 등록을 뜻합니다. 발행 성공 시 기존 행을 삭제하고, 실패 시 원래 이벤트 ID로 다시 시도합니다.

## 중복 전달과 오래된 상태

- 텍스트와 이미지 채팅은 전송 요청에서 메시지와 outbox를 같은 DB 트랜잭션에 저장합니다. 채팅 소비자는 저장된 행을 재사용하고, 아직 저장되지 않은 입퇴장·이전 버전 메시지는 배치로 저장합니다.
- 채팅은 같은 배치의 동일 ID를 한 번만 전달합니다. Redis 전달 완료 표시가 있으면 WebSocket 재전송을 생략합니다. 표시는 송신 후 기록해 DB 저장 뒤 송신 실패가 생겨도 재시도할 수 있습니다.
- WebSocket 송신과 Redis 표시 사이의 종료까지 원자적으로 묶을 수는 없으므로 클라이언트의 기존 메시지 ID 중복 제거도 유지합니다. 소켓·SSE 단계는 최종 사용자 수신을 보장하지 않습니다.
- 기존 채팅이 삭제·수정된 경우 오래된 생성 이벤트를 다시 방송하지 않습니다.
- 알림은 DB의 최신 알림 상태를 다시 읽습니다. Redis Lua로 이벤트 ID 확인과 Pub/Sub 발행을 한 연산에서 처리합니다. 기존 header 없는 이벤트는 알림 내용·상태·갱신 시각의 해시를 사용합니다. 구독 서버가 없을 때는 중복 방지 표시를 남기지 않습니다.
- 중복 방지 key는 기본 30일 TTL이며 Redis 데이터가 제거되거나 TTL이 지나면 중복 전달될 수 있습니다. 여러 애플리케이션 인스턴스로 채팅을 운영할 때는 기존 로컬 WebSocket broker의 인스턴스 간 fan-out도 별도로 구성해야 합니다.

## 지연과 토픽 설정

Kafka 운영 화면의 **관리 메뉴**에서 개요, 브로커, 토픽, 소비자 그룹, 활동 분석, 실패 · 재처리 중 하나를 선택합니다. 참고 소스와 적용/제외 범위는 [Kafka UI 통합 안내](kafka-ui-reference.md)를 확인하세요. 토픽/그룹 이름을 선택하면 파티션·설정·멤버 상세가 표시되며, 메타데이터 조회는 읽기 전용입니다.

운영 페이지에서 기본·푸시·활동 분석·DLT 보관 그룹의 파티션별 committed/end offset, lag, outbox 최장 대기 시간과 실패 건수를 확인합니다. broker 조회는 서버에서 10초 캐시하고 화면은 15초마다 갱신합니다. 커밋 위치를 모르는 비어 있지 않은 파티션은 지연을 0으로 표시하지 않습니다. 현재 지연 경고는 운영 화면에 표시하며 별도 푸시 알림은 보내지 않습니다.

시작 시 운영 토픽 7개 중 누락된 토픽만 생성합니다. **기존 토픽의 파티션 수·복제 수·보관 정책은 자동 수정하지 않으며**, 설정값과 다르면 경고합니다. 기존 토픽은 운영자가 Kafka 관리 도구로 계획적으로 조정해야 합니다. 파티션 수 변경은 같은 key가 다른 파티션으로 이동할 수 있어 채팅 순서에 영향을 줍니다.

설정 기본값은 단일 broker에 맞췄습니다. `acks=all`만으로 복제본이 추가되지는 않습니다. 다중 broker로 전환할 때 실제 broker 수에 맞춰 replication-factor/min-in-sync-replicas를 조정하세요.

```properties
kafka.operations.provision-topics=true
kafka.operations.chat-partitions=1
kafka.operations.notification-partitions=1
kafka.operations.activity-partitions=1
kafka.operations.dead-letter-partitions=1
kafka.operations.replication-factor=1
kafka.operations.min-in-sync-replicas=1
kafka.operations.retention-days=7
kafka.operations.dead-letter-retention-days=14
kafka.operations.consumer-retries=3
kafka.operations.consumer-retry-delay-ms=1000
kafka.operations.chat-concurrency=1
kafka.operations.notification-concurrency=1
kafka.operations.lag-warning-threshold=100
kafka.operations.outbox-warning-seconds=60
kafka.operations.dedup-ttl-seconds=2592000
kafka.operations.replay-history-days=30
kafka.operations.replay-poll-ms=5000
kafka.operations.cleanup-cron=0 30 3 * * *
```

토픽을 인프라에서 생성하는 환경은 `provision-topics=false`로 설정하고 DLT 네 개도 사전 생성하세요. 소비자의 자동 토픽 생성은 꺼져 있습니다. DLT는 파티션을 독립적으로 선택하므로 원본과 파티션 수가 같을 필요는 없습니다.

## 활동 분석 배포

1. 기존 인스턴스를 중지하고 DB를 백업한 뒤 [마이그레이션](../src/main/resources/db/mysql/V20261228_01__activity_stream.sql)을 적용하세요. 기존 DLT의 유일 인덱스까지 변경되므로 자동 DDL에만 의존하지 않습니다. 기존 이벤트는 채널 ALL입니다. 구버전은 ACTIVITY Outbox를 처리할 수 없으므로 혼합 배포하지 않습니다.
2. 기존 네 토픽 외에 `topic2.push.DLT`, `study.activity.v1`, `study.activity.v1.DLT`를 준비합니다. 브로커와 DB, Redis는 기존 것을 사용합니다. 앱이 그룹 오프셋을 읽을 수 있어야 합니다. 기본 1파티션을 유지하고, 처리량과 DB 부하를 관찰한 뒤 늘리세요.
3. `topic2`에서 기존 그룹은 SSE, `{group-id}.push`는 기기 푸시를 처리합니다. 신규 푸시 그룹은 earliest에서 시작하되 분리 헤더가 없는 과거 레코드는 건너뜁니다. 전환 전 미처리 레코드만 원래 그룹에서 두 채널로 전송합니다. WEB/PUSH 실패를 재발행하면 해당 채널만 실행됩니다.
4. 앱 내부의 Kafka Streams가 `{group-id}.activity-v1`로 실행됩니다. 스케줄링이 비활성화된 환경에서는 실행하지 않습니다. `/admin/kafka#activity`에서 그룹 지연·실패를 확인한 뒤 처음 한 번 **활동 복구 및 검색어 재생성**을 실행해 기존 공개 게시글을 색인하세요. 과거 활동 자체를 추정하지 않습니다.

## 집계와 복구

- 활동 토픽은 버전, 발생 시각(epoch ms), UUID, 종류, 내부 회원·대상 식별자만 기록합니다. 본문·이메일·잔액·금액·계좌번호는 넣지 않습니다. 식별자는 익명 데이터가 아니므로 토픽과 DB의 접근을 제한합니다. 처리기는 이벤트 ID별로 MySQL에 한 번만 반영하고, DB에서 발생 시각 구간을 집계합니다. 활동은 90일 보관합니다. 일자 경계는 서울 시간입니다.
- 게시글 홈의 **인기 · 추천 게시글**은 최근 1시간, 오늘, 최근 7일을 지원합니다. 조회 1, 반응 3, 댓글 5, 저장 7, 공유 10점입니다. 댓글은 ID별, 나머지는 종류별 회원당 한 번만 집계하며 반응·저장 취소 및 댓글 삭제를 반영합니다. Redis에 최대 300건의 ID와 점수를 45초 캐시합니다. 커밋 이후 변경된 게시글은 다음 요청에서 점수를 다시 계산하며 장애 시 DB로 조회합니다. 추천은 30일간 관심 작성자의 새 글과 주간 인기 글에서 본인 글·기존 활동 글을 제외합니다. 공개 무료 글과 현재 숨김 설정을 다시 검사합니다.
- 검색 기록, 활동 달력, Redis 실시간 신호의 수집 범위와 보관 기간은 [Redis 운영 가이드](redis-features.md)를 참고하세요.
- **내 활동**에는 주간·월간 활동 횟수가 나옵니다. 완료 횟수는 미완료에서 완료로 바뀐 횟수입니다. 관리자는 일·7일·30일 활성 회원, 전일 재방문, 가입 후 글 작성, 알림 발행 요청(수신 아님), 1시간 채팅 및 24시간 추이를 봅니다. 채팅은 입퇴장을 제외한 텍스트와 이미지 전송 기준입니다.
- 신고는 금칙어 신청을 제외합니다. 검토 기준은 서로 다른 신고자 10분 5명 또는 회원 대상 1시간 10명, 한 신고자의 5분 20건입니다. 처리 완료·반려·취소는 제외합니다. 이체·결제는 취소를 빼고 회원별 5분간 10건 또는 송금·입금 상대 5명 기준입니다. 관리자에게만 검토를 요청하며 거래 승인·제재를 자동 실행하지 않습니다.
- 통합 검색과 게시글 검색에서 두 글자 이상의 단어를 입력하면 MySQL 접두어 인덱스에서 최대 8개를 제안합니다. 공개 무료 본문의 앞쪽 고유 단어 64개까지 대상으로 하며 응답 전에 원문을 확인합니다. 기존 검색 API의 검색 결과·권한과 개인 기록 검색은 변경하지 않습니다.
- 관리자 전용 POST `/api/admin/kafka/activity/replay`는 기존 CSRF 토큰을 요구합니다. 한 인스턴스에서 동시에 한 번만 실행합니다. 활동 토픽의 남은 가장 이른 위치부터 실행 시점에 **커밋된 위치 직전**까지만 읽고 실시간 그룹의 오프셋은 변경하지 않습니다. 누락된 활동을 복원하고 현재 게시글에서 색인을 다시 만듭니다. 이미 저장된 활동은 덮어쓰지 않으며 알림·거래·신고 조치를 재실행하지 않습니다. DLT 복구는 기존 실패 탭에서 별도로 진행하세요. Kafka 보관 기간(기본 7일)을 넘긴 유실 내역은 DB 백업으로 복구해야 합니다.
- 복구 상태는 프로세스 메모리에 있고 실행 주체와 결과는 서버 로그에 남습니다. 재시작 후 중단된 작업은 다시 요청할 수 있습니다. 활동 분석이 멈추면 DLT 발행 가능 여부와 브로커, DB를 점검한 후 앱을 재시작하세요.
