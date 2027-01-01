# 기존 MySQL의 스키마 변경 이력 관리

서버 시작과 별도로 배포 담당자가 실행하는 Gradle 작업입니다. 실행용 JAR에는 Flyway를 포함하지 않습니다. 일반 테스트와 빌드, 서버 재시작에서는 이 도구가 SQL을 실행하지 않습니다. 기존 서비스의 Hibernate 설정은 그대로 유지하므로 자동 DDL을 쓰는 환경은 아래 전환 절차를 확인합니다.

## 처음 전환할 때

1. 서비스 쓰기를 중지할 수 있는 시점을 정하고 백업과 복원본을 준비합니다. 먼저 복원본에서 전환 과정을 검증합니다. `src/main/resources/db/mysql`의 SQL은 기존 테이블에 적용하는 변경본입니다. 빈 스키마의 전체 초기화에는 사용할 수 없습니다.
2. 배포 환경에서 `STUDY_MIGRATION_URL`에 `jdbc:mysql://호스트:포트/데이터베이스` 형식의 주소를 지정합니다. 사용자와 암호는 `STUDY_MIGRATION_USER`와 `STUDY_MIGRATION_PASSWORD`로 주입합니다. 서버 설정이나 기본 접속 정보는 읽지 않습니다.
3. `./gradlew migrationInfo`로 마이그레이션 목록을 확인합니다. 실제 테이블과 인덱스, 데이터 변환 여부 및 이전 배포 이력을 SQL과 비교해 빠짐없이 적용한 마지막 버전을 확인합니다. 기존 `study_schema_migration` 테이블만으로는 모든 적용 버전을 판단할 수 없습니다.
4. 확인한 버전을 파일명의 `yyyyMMdd_NN` 형식으로 `STUDY_BASELINE_VERSION`에 지정하고 `./gradlew migrationBaseline`을 한 번만 실행합니다. 그 버전까지의 SQL은 실행 없이 적용한 것으로 기록됩니다. 파일이 없거나 이력 테이블이 이미 있거나 주요 테이블이 없는 경우 실행을 거절합니다.
5. 아래 배포 작업을 실행하고 서비스 시작과 조회를 검증합니다. Hibernate에 맡겼던 스키마 변경도 SQL로 모두 관리할 수 있는지 확인한 뒤 해당 환경에서 `SPRING_JPA_HIBERNATE_DDL_AUTO=validate`로 전환합니다.

## 이후 배포

```sh
./gradlew migrationInfo
./gradlew migrateDatabase validateMigrations
```

새 변경은 기존 파일을 수정하지 않고 더 큰 버전의 `VyyyyMMdd_NN__description.sql` 파일로 추가합니다. 적용 결과와 체크섬은 `flyway_schema_history`에 남습니다. 검증이 실패하면 서버 배포를 중지합니다. MySQL DDL은 일부만 적용될 수 있으므로 실패 지점과 복원본을 대조합니다. 자동 복구나 이력 삭제 작업은 제공하지 않습니다.

`.github/workflows/migrations.yml`은 일회용 MySQL에 최소한의 기존 테이블과 예시 행을 생성하고, 기준 버전 등록과 이후 변경 적용, 반복 실행 및 데이터 보존을 확인합니다. 새 SQL이 다른 기존 테이블에 의존하면 `src/test/mysql/pre-flyway.sql`의 테스트 스키마도 보완합니다.

## 종료된 기능의 테이블 정리

[`V20270101_01`](../src/migration/java/spring/study/migration/V20270101_01__drop_retired_tables.java)은 **데이터가 남아 있어도 대상 테이블을 통째로 삭제합니다.** [`V20261230_01`](../src/migration/java/spring/study/migration/V20261230_01__retire_empty_tables.java)에서 빈 테이블만 정리한 DB에도 `./gradlew migrateDatabase validateMigrations` 실행 시 한 번 적용됩니다. 서버 재시작만으로는 실행되지 않습니다. 처음 기준선을 등록할 때는 실제 적용한 마지막 SQL 버전을 지정합니다.

- **대상**은 `login_ip_attempt`, `client_error_ip_attempt`, `ip`, `book`, `book_borrow`, `image_cleanup_task`, `diary_todo`, `book_review`, `game_score`, `weekly_game_score`입니다. 다른 테이블에는 삭제를 시도하지 않습니다.
- **삭제 범위**에는 과거 미니게임 점수와 독후감도 들어갑니다. 옛 일기별 할 일은 `todo`로 이관되지 않습니다. `image_cleanup_task`의 대기 작업은 실행하지 않고 기록만 삭제하므로 저장소의 원본 파일은 그대로 남습니다. 삭제 후에는 백업에서 복원해야 합니다.
- **삭제 조건**은 과거 컬럼 이름·기본 자료형·기본 키와 일치하는 InnoDB 테이블입니다. 다른 테이블의 외래 키나 뷰가 참조하거나 자체 트리거 또는 예상 밖의 외래 키가 있으면 유지합니다. 외래 키 검사가 꺼져 있어도 건너뜁니다. 삭제 직전 해당 테이블의 쓰기 잠금을 얻고 조건을 다시 검사합니다.
- **배포 전**에는 구버전 쓰기와 외부 작업을 중지하고 백업을 확인합니다. 다른 스키마, 프로시저, 외부 서비스에서 참조하는지도 확인합니다. [점검 SQL](../tools/db-tables/audit.sql)로 미리 목록을 볼 수 있습니다. 배포 계정에는 `LOCK TABLES`와 `DROP` 권한이 필요합니다. 전역 또는 해당 스키마의 `SELECT`, `SHOW VIEW`, `TRIGGER` 직접 권한을 확인할 수 없으면 숨겨진 의존성이 있을 수 있어 정리를 건너뜁니다.
- **결과**는 배포 로그의 `V20270101_01`에서 확인합니다. `DROPPED`는 삭제 완료, `ABSENT_OR_NOT_INNODB`는 대상 없음 또는 엔진 불일치, `SCHEMA_CHANGED`는 구조 차이, `SKIPPED`는 권한 확인 불가를 뜻합니다. 이전 버전의 `HAS_ROWS`는 당시의 결과입니다. 새 버전이 성공으로 기록되면 건너뛴 테이블과 나중에 다시 만든 테이블도 이후 배포에서 재검사하지 않습니다. 잠금 실패나 SQL 오류로 배포가 중단되면 이미 완료된 DDL을 확인합니다.

이후 따로 정리가 필요할 때만 [수동 점검 절차](../tools/db-tables/README.md)를 사용합니다. 이전에 적용한 버전의 코드와 SQL은 변경하지 않습니다.

## 20261217_01 배포 전 점검

[관계·작업 큐·조회 인덱스 변경](../src/main/resources/db/mysql/V20261217_01__delivery_and_relationships.sql)은 기존 테이블이 있는 MySQL용입니다. 신규 빈 DB에 바로 실행하지 않습니다. 운영 쓰기를 중지하고 백업한 뒤 다음 조회를 먼저 실행합니다.

```sql
SELECT `member`, board, COUNT(*) AS copies FROM favorite
GROUP BY `member`, board HAVING COUNT(*) > 1;

SELECT follower, `following`, COUNT(*) AS copies FROM follow
GROUP BY follower, `following` HAVING COUNT(*) > 1;
```

- 결과가 있으면 배포를 중단합니다. 어떤 행을 보존할지 확인한 뒤 별도 승인된 작업으로 정리합니다. 마이그레이션은 기존 행을 삭제하거나 임의로 합치지 않습니다.
- 기존 서버의 쓰기와 Outbox 소비를 멈춘 상태에서 위의 배포 작업을 실행합니다. 이전 코드에는 발행 토큰 확인이 없으므로 두 버전의 발행 작업자를 함께 실행하지 않습니다. 대용량 게시글·채팅 인덱스의 생성 시간과 여유 디스크를 복원본에서 확인합니다.
- 이 버전은 관계 유일 제약 2개, `kafka_outbox_event.dispatch_token`, `memo_draft_cleanup` 및 조회 인덱스를 추가합니다. 기존 `admin_file.s3_version_id`가 없다면 [관리자 파일 배포 안내](admin-file-storage.md)도 확인합니다. 이전에 탈퇴한 회원의 Redis 키를 소급 삭제하지 않습니다.

복원본에서 마이그레이션과 애플리케이션 기동을 모두 검증한 경우에만 아래 운영 설정을 사용합니다. Flyway의 이력 검증과 Hibernate의 엔티티 매핑 검증은 별개입니다. 일반 개발 실행과 외부 `application.properties`는 변경하지 않습니다.

```sh
# JAR: 기존 환경과 외부 설정 경로를 유지하고 기동 인수만 추가
java -jar build/libs/study-0.0.1-SNAPSHOT.jar --spring.jpa.hibernate.ddl-auto=validate

# Compose: 운영용 덮어쓰기를 함께 지정
docker compose -f docker-compose.yml -f docker-compose.production.yml up -d app
```

기동이 실패하면 자동 DDL로 우회하지 말고 누락된 변경을 검토합니다. 배포 후에는 같은 게시글 좋아요 재요청, 서로 다른 방의 메시지 전송, 관리자 파일 재업로드·다운로드와 관리자 대기열을 확인합니다.

## 20261221_01 유료 게시글

[게시글 결제 SQL](../src/main/resources/db/mysql/V20261221_01__board_payments.sql)은 기존 `board`에 가격, 소개, 정산 계좌를 추가하고 기존 글의 가격은 0원으로 둡니다. `board_purchase`는 결제 거래 번호를 기본 키로 사용하고 구매자와 게시글 조합에 유일 제약을 둡니다. 회원 탈퇴나 글의 영구 삭제로 열람권이 사라져도 계좌 거래는 유지합니다.

1. 백업을 마치고 이전 버전 서버의 트래픽을 중지합니다. 구버전은 구매 여부를 검사하지 않으므로 유료 게시글이 생긴 뒤에는 구버전에서 조회를 제공하면 안 됩니다.
2. 기존 MySQL에서 `./gradlew migrateDatabase validateMigrations`를 실행한 뒤 새 서버를 기동합니다. 유료 사진은 파일별로 AES-GCM 암호화하여 기존 이미지 버킷에 저장합니다. `board_img.photo_key`에 복호화 키가 있으므로 DB 백업의 접근 권한을 제한하고 이미지와 함께 복원해야 합니다. 이미지 버킷의 읽기, 쓰기, 삭제 권한을 확인합니다.
3. 테스트 회원 두 명으로 구매 전 소개만 보이는지, 결제 후 사진과 본문이 열리는지, 두 계좌의 거래 내역에 동일 금액이 기록되는지 확인합니다. 반복 구매 시 잔액과 원장 건수가 바뀌지 않아야 합니다.

## 20261221_02 일기 비공개 전환

이전 서버의 쓰기를 중지하고 [일기 비공개 전환 SQL](../src/main/resources/db/mysql/V20261221_02__private_diaries.sql)을 기존 마이그레이션 순서에 따라 적용합니다. 기존 일기의 공개 범위를 모두 `PRIVATE`로 바꾸고 같은 값만 저장할 수 있게 기본값과 제약 조건을 설정합니다. 이 변경은 회원과 게시글의 공개 범위에 영향을 주지 않습니다. 새 서버는 구버전 앱의 일기 공개 범위 입력을 무시합니다.

## 20261221_03 금칙어 신청 통합

기존 서버를 중지한 뒤 [신고 확장 SQL](../src/main/resources/db/mysql/V20261221_03__word_reports.sql)을 적용하고 새 서버를 시작합니다. 기존 신고 내역은 유지됩니다. 신고 대상에 `FORBIDDEN_WORD`, 처리 조치에 `REGISTER_WORD`가 추가됩니다. `report.pending_word`는 접수 대기와 검토 중에만 값을 가지며 같은 단어의 동시 접수를 막습니다.

이전 금칙어 신청에는 신청자 정보가 없어 관리자 금칙어 목록에서 계속 처리합니다. 새 신청은 신고 내역에서 처리하며 승인된 단어만 필터에 등록됩니다. 당시 보존한 미니게임 점수 테이블은 [20270101_01의 정리 대상](#종료된-기능의-테이블-정리)입니다.

## 20261221_04 후원과 더치페이

1. 백업 후 기존 서버의 거래 처리를 중지하고 앞선 마이그레이션을 순서대로 적용합니다. 이력이 관리되는 DB에서는 `./gradlew migrateDatabase validateMigrations`로 [후원과 정산 SQL](../src/main/resources/db/mysql/V20261221_04__support_and_expenses.sql)을 적용·검증한 뒤 새 서버를 시작합니다.
2. `member.support_account`의 초기값은 NULL입니다. `account_transaction.payment_purpose`로 후원과 정산을 구분하며 기존 결제의 NULL 값은 게시글 구매로 표시합니다. 이전 클라이언트는 후원과 정산도 게시글 구매로 표시할 수 있으므로 정적 파일을 함께 배포합니다.
3. `support_payment`와 `split_bill`은 회원별 요청 번호, `split_share`는 정산별 참여자와 거래 번호의 중복을 차단합니다. 회원 탈퇴 시 관련 후원 메시지가 지워지며, 납부자가 탈퇴하면 정산 내역에서 납부자의 연결만 해제합니다. 채팅방 삭제 시 정산 요청과 참여 내역은 지워집니다. 계좌 거래는 유지합니다.
4. 테스트 회원 두 명의 모의 계좌로 후원 수신 설정, 소액 후원, 채팅방 정산 요청과 납부, 양쪽 거래 내역 및 알림 이동을 확인합니다. 일반 이체의 최소 금액은 그대로 유지됩니다.

## 20261222_01 게시글 반응 통합

1. 기존 서버의 쓰기를 중지하고 백업합니다. 이력이 관리되는 DB에서 `./gradlew migrateDatabase validateMigrations`로 [반응 통합 SQL](../src/main/resources/db/mysql/V20261222_01__board_reactions.sql)을 적용한 뒤 새 서버를 시작합니다. 앱은 서버 이후에 배포합니다.
2. `favorite.emoji`는 기존 좋아요에 ❤️를 채웁니다. 같은 회원이 같은 글에 직접 고른 이모지가 있으면 그 값을 우선합니다. 이모지만 있던 경우에도 글과 회원이 존재하면 반응 한 건을 생성합니다. 기존 `member_mark`의 `BOARD_EMOJI`는 복구용으로 남겨 두며 채팅 반응은 그대로 유지합니다.
3. 게시글 반응의 저장과 집계는 `favorite`만 사용합니다. 피드와 상세 응답의 `reaction`은 본인이 고른 이모지입니다. 이전 클라이언트의 `like`는 반응 여부, `like_count`는 전체 반응 수를 나타냅니다. 이모지를 변경한 뒤 총인원과 알림 수가 그대로인지 확인합니다.

## 20261222_02 독후감 기능 종료

기존 서버의 쓰기를 중지하고 백업 후 [독후감 종료 SQL](../src/main/resources/db/mysql/V20261222_02__retire_book_reviews.sql)을 적용합니다. 기존 `book_review` 테이블이 있으면 Hibernate 자동 DDL을 사용하는 환경에서도 새 서버 시작 전에 이 변경이 필요합니다.

이 버전은 이전 데이터를 유지하고 작성자 외래 키에 `ON DELETE CASCADE`를 설정합니다. 회원 탈퇴 시 이전 서버가 처리하던 해당 회원의 독후감 삭제를 MySQL이 수행합니다. 테이블이 없는 환경에서는 새로 만들지 않습니다. 이후 [20270101_01](#종료된-기능의-테이블-정리)에서 조건을 통과하면 독후감과 테이블을 함께 삭제합니다. 이전 앱의 메뉴가 남지 않도록 앱도 함께 업데이트합니다.

## 20261230_05 관리자 대시보드와 이용 통계

[대시보드와 이용 통계 SQL](../src/main/resources/db/mysql/V20261230_05__admin_dashboard_and_usage.sql)은 배포 시 `migrateDatabase`에서 실행됩니다. `resource_point.peak_online`은 기존 기록에 `NULL`을 유지합니다. 배포 후 새로 수집한 접속자 수부터 표시하며 0명도 실제 측정값으로 보관합니다.

회원·댓글·답글의 등록 시각과 신고·장애의 상태별 최신순 조회를 위한 인덱스를 추가합니다. 데이터가 많다면 복원본에서 인덱스 생성 시간과 디스크 여유 공간을 먼저 확인합니다.
