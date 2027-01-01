# MySQL 테이블 점검과 종료 테이블 정리

**일반 배포에서는 별도 SQL을 실행할 필요가 없습니다.** `./gradlew migrateDatabase validateMigrations`에 포함된 [Flyway 정리 작업](../../docs/schema-migrations.md#종료된-기능의-테이블-정리)은 구조와 의존성 검사를 통과한 테이블을 **데이터와 함께 삭제합니다.** 각 버전은 성공 후 다시 실행되지 않습니다. 아래 2~3단계의 수동 도구는 기존 10개 중 빈 테이블만 정리하며 JDBC 세션 테이블은 처리하지 않습니다.

2026-12-30 서버 코드 기준으로 JPA 엔티티 88개, 컬렉션 4개, 채팅 JDBC 전용 8개가 사용됩니다. 1단계는 배포 전후에 선택적으로 실행할 수 있습니다. 2~3단계는 추후 수동 정리가 필요할 때만 사용합니다. 수동 생성기는 컬럼 이름을 비교하므로 기본 키와 자료형도 직접 대조하세요.

## 1. 전체 목록 확인

프로젝트 루트에서 MySQL 8 이상을 사용합니다. 아래 `study-admin`은 접속 정보를 저장한 로컬 MySQL 로그인 경로의 예시입니다. 실제 접속 옵션과 스키마 이름을 사용하세요.

```sh
DB_NAME=study
mysql --login-path=study-admin --database="$DB_NAME" --table < tools/db-tables/audit.sql
```

첫 결과는 현재 계정에 보이는 테이블과 뷰, 용량, 참조 관계, 트리거 수를 표시합니다. 두 번째 결과는 실제로 존재하는 종료 테이블에 대해 `EXISTS`로 한 행이라도 있는지 확인합니다. 회원 정보나 글 본문은 출력하지 않습니다.

| 분류 | 의미와 처리 |
| --- | --- |
| `JPA`, `COLLECTION`, `JDBC` | 현재 사용 중입니다. 데이터가 없어도 유지합니다. |
| `HISTORY` | `flyway_schema_history`, `study_schema_migration`은 이력 확인용으로 유지합니다. |
| `VIEW`, `REVIEW` | 뷰 또는 목록 밖 테이블입니다. 외부 서비스, 배치, 운영 도구의 사용 여부를 확인합니다. 정리 SQL에서 제외합니다. |
| `MISSING_*` | 코드에서 기대한 테이블이 보이지 않습니다. 스키마·권한·배포 버전을 확인합니다. |
| `RETIRED` | 아래 12개에만 해당합니다. `estimated_rows`는 추정치입니다. 배포 전 두 번째 결과에서 `has_rows = 1`인 테이블의 백업을 확인합니다. |

| 종료 후보 | 확인할 사항 |
| --- | --- |
| `login_ip_attempt`, `client_error_ip_attempt` | [예전 IP 차단 규칙](../../docs/access-protection.md#4-기존-기록과-전환)을 사용하는 인스턴스가 모두 종료됐는지 확인합니다. `blocked_ip`는 계속 사용합니다. |
| `ip` | 과거 회원별 IP 기록입니다. 이름이 짧아 다른 시스템의 동명 테이블인지 확인합니다. |
| `book`, `book_borrow` | 이전 도서·대출 기능입니다. 대출 기록에 다른 서비스가 접근하는지 확인합니다. |
| `diary_todo` | [이전 일기별 할 일](../../docs/todo-service.md#일기-안의-할-일을-사용하던-버전에서-전환)입니다. 현재 `todo`로 자동 이관되지 않습니다. |
| `image_cleanup_task` | 미처리 작업도 삭제됩니다. 원본 이미지는 지우지 않으며 현재 대기열 `image_deletion`은 유지합니다. |
| `game_score`, `weekly_game_score`, `book_review` | 기존에 보존했던 미니게임 점수와 독후감도 이번 삭제 대상입니다. |
| `SPRING_SESSION`, `SPRING_SESSION_ATTRIBUTES` | JDBC 세션과 그 속성입니다. 다른 앱이 이 DB에 세션을 저장하지 않는지 확인합니다. `V20270101_02`에서 두 테이블을 함께 검사하고 정리합니다. |

## 2. 수동으로 선택한 빈 테이블의 정리 SQL 생성

기존 서버의 쓰기와 관련 배치를 중지하고, 적용 대상과 백업 복원 가능 여부를 확인합니다. 이전 마이그레이션과 구버전 서버는 종료 테이블을 참조할 수 있습니다. 현재 버전으로 전환을 마친 뒤 복원본에서 먼저 검증하세요. 메타데이터는 계정 권한에 따라 일부가 보이지 않을 수 있으므로 다른 스키마의 참조, 프로시저·이벤트·외부 작업도 확인합니다.

아래 두 이름은 예시입니다. 확인한 이름만 쉼표로 구분해 지정합니다. 생성 파일에는 서버·스키마 식별값이 들어가므로 로컬에만 보관합니다.

```sh
PLAN=$(mktemp)
mysql --login-path=study-admin --database="$DB_NAME" --batch --raw --skip-column-names \
  --init-command="SET @retire='login_ip_attempt,client_error_ip_attempt'" \
  < tools/db-tables/prepare-empty.sql > "$PLAN"
cat "$PLAN"
```

지정하지 않은 이름, 미등록 이름, 존재하지 않는 테이블, 뷰, InnoDB가 아닌 테이블, 과거 컬럼 이름 목록과 다른 테이블은 출력하지 않습니다. `member`, `board`, `room`, `todo`의 식별 컬럼이 보이지 않아도 출력하지 않습니다. 생성에 실패하거나 결과가 비어 있으면 멈추고 점검 결과를 확인합니다.

## 3. 검토한 SQL만 별도 실행

MySQL DDL은 롤백할 수 없습니다. 계획 파일의 대상과 조건을 확인한 뒤 같은 서버·스키마에서 새 연결로 실행합니다. 오류 발생 시 중단하도록 `--force`를 사용하지 마세요. 테이블별로 잠금을 얻으므로 실행 중 접근이 잠시 대기할 수 있습니다.

```sh
mysql --login-path=study-admin --database="$DB_NAME" --skip-reconnect --batch < "$PLAN"
mysql --login-path=study-admin --database="$DB_NAME" --table < tools/db-tables/audit.sql
```

실행 결과가 `DROP_EMPTY`인 테이블만 삭제됩니다. `HAS_ROWS`는 점검 이후 추가된 행을 포함해 데이터가 있는 경우입니다. 서버·스키마 불일치, 외래 키 검사 비활성화, 컬럼 변경, 들어오는 외래 키, 예상하지 못한 외래 키, 참조 뷰 또는 트리거가 감지되면 해당 테이블을 건너뜁니다. 잠금 실패 등으로 실행이 중단되면 앞서 처리한 테이블은 이미 삭제됐을 수 있습니다. 기존 파일을 재실행하기 전에 1단계부터 다시 확인합니다.

코드나 스키마가 바뀌면 `audit.sql`의 사용 목록과 `prepare-empty.sql`의 허용 목록을 함께 검토합니다. 기존 Flyway SQL과 적용 이력은 변경하지 않습니다.
