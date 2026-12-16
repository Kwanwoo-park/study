# 기존 MySQL의 스키마 변경 이력 관리

서버 시작과 별도로 배포 담당자가 실행하는 Gradle 작업입니다. 실행용 JAR에는 Flyway를 포함하지 않습니다. 일반 테스트와 빌드, 서버 재시작에서는 이 도구가 SQL을 실행하지 않습니다. 기존 서비스의 Hibernate 설정은 그대로 유지하므로 자동 DDL을 쓰는 환경은 아래 전환 절차를 확인합니다.

## 처음 전환할 때

1. 서비스 쓰기를 중지할 수 있는 시점을 정하고 백업과 복원본을 준비합니다. 먼저 복원본에서 전환 과정을 검증합니다. `src/main/resources/db/mysql`의 SQL은 기존 테이블에 적용하는 변경본입니다. 빈 스키마의 전체 초기화에는 사용할 수 없습니다.
2. 배포 환경에서 `STUDY_MIGRATION_URL`에 `jdbc:mysql://호스트:포트/데이터베이스` 형식의 주소를 지정합니다. 사용자와 암호는 `STUDY_MIGRATION_USER`와 `STUDY_MIGRATION_PASSWORD`로 주입합니다. 서버 설정이나 기본 접속 정보는 읽지 않습니다.
3. `./gradlew migrationInfo`로 SQL 목록을 확인합니다. 실제 테이블과 인덱스, 데이터 변환 여부 및 이전 배포 이력을 SQL과 비교해 빠짐없이 적용한 마지막 버전을 확인합니다. 기존 `study_schema_migration` 테이블만으로는 모든 적용 버전을 판단할 수 없습니다.
4. 확인한 버전을 파일명의 `yyyyMMdd_NN` 형식으로 `STUDY_BASELINE_VERSION`에 지정하고 `./gradlew migrationBaseline`을 한 번만 실행합니다. 그 버전까지의 SQL은 실행 없이 적용한 것으로 기록됩니다. 파일이 없거나 이력 테이블이 이미 있거나 주요 테이블이 없는 경우 실행을 거절합니다.
5. 아래 배포 작업을 실행하고 서비스 시작과 조회를 검증합니다. Hibernate에 맡겼던 스키마 변경도 SQL로 모두 관리할 수 있는지 확인한 뒤 해당 환경에서 `SPRING_JPA_HIBERNATE_DDL_AUTO=validate`로 전환합니다.

## 이후 배포

```sh
./gradlew migrationInfo
./gradlew migrateDatabase validateMigrations
```

새 변경은 기존 파일을 수정하지 않고 더 큰 버전의 `VyyyyMMdd_NN__description.sql` 파일로 추가합니다. 적용 결과와 체크섬은 `flyway_schema_history`에 남습니다. 검증이 실패하면 서버 배포를 중지합니다. MySQL DDL은 일부만 적용될 수 있으므로 실패 지점과 복원본을 대조합니다. 자동 복구나 이력 삭제 작업은 제공하지 않습니다.

`.github/workflows/migrations.yml`은 일회용 MySQL에 최소한의 기존 테이블과 예시 행을 생성하고, 기준 버전 등록과 이후 변경 적용, 반복 실행 및 데이터 보존을 확인합니다. 새 SQL이 다른 기존 테이블에 의존하면 `src/test/mysql/pre-flyway.sql`의 테스트 스키마도 보완합니다.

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
