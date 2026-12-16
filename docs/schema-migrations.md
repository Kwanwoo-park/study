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
