# 할 일과 집중 타이머

개인 할 일, 배정받은 그룹 할 일, 집중 타이머를 같은 화면에서 전환합니다. 개인 할 일과 그룹 할 일의 소유권과 접근 권한은 각각 유지됩니다.

## 화면과 API

- 주 메뉴와 **내 작업실 → 할 일**은 같은 `/todo` 개인 할 일 목록을 엽니다. `/todo/list`도 같은 화면으로 연결됩니다.
- **그룹 할 일**(`/todo#group`)에서 담당 업무를 확인하고 모임에서 관리합니다. **집중 타이머**(`/todo#focus`)에서 개인·그룹 할 일을 선택하거나 자유 집중을 시작합니다.
- 미완료·완료 구역을 함께 표시하며 각각 20개씩 페이지를 나눕니다. 미완료는 생성 시각 내림차순, 완료는 완료 시각 내림차순으로 표시합니다.
- **내 기록 → 주간 회고**(`/todo/week`)에서 월요일부터 일요일까지 완료한 할 일과 작성한 다이어리를 조회합니다. `weeksAgo`는 현재 주부터 최대 52주 전까지 선택합니다.
- `GET /api/todo?page=0&size=20`으로 본인 목록을 조회합니다. `completed=true/false`로 완료 상태를 고르고, 미완료 항목에는 `due=OVERDUE`, `TODAY`, `UPCOMING` 필터를 사용할 수 있습니다. 기한 필터 결과는 마감일·ID 오름차순입니다.
- `GET /api/todo/{id}`: 본인의 할 일 한 건 조회.
- `POST /api/todo`에 `{ "content": "할 일", "dueDate": "2026-11-30" }`를 보내 작성합니다. 마감일은 선택 항목입니다.
- `PATCH /api/todo/{id}`: `{ "content": "수정 내용" }`로 내용만 변경.
- `PATCH /api/todo/{id}/due-date`에 `{ "dueDate": "2026-11-30" }`를 보내 하루 일정으로 변경합니다. `{ "dueDate": null }`을 보내면 시작일과 마감일을 모두 지웁니다.
- `PATCH /api/todo/{id}/completion`: `{ "completed": true }`로 완료 여부만 변경. `false`로 되돌릴 수 있습니다.
- `DELETE /api/todo/{id}`: 본인 항목 삭제.

내용은 공백만 입력할 수 없고 최대 255자입니다. 로그인 회원을 서버에서 결정하며, 다른 회원의 항목은 관리자라도 이 API로 조회·변경할 수 없습니다. 일기 삭제에는 영향을 받지 않고, 회원 탈퇴 시에는 해당 회원의 할 일을 삭제합니다.

완료로 바뀔 때 `completedAt`을 기록하고, 미완료로 되돌리면 지웁니다. 내용 수정이나 이미 완료된 항목에 대한 중복 완료 요청은 완료 시각을 바꾸지 않습니다. 다시 완료하면 새 완료 시각을 기록합니다.

## 여러 날에 걸친 할 일

웹에서 **날짜 · 기간 · 반복 설정 → 일정 유형 → 여러 날**을 고릅니다. 작업실 달력에서 **+ 할 일**로 이동하면 선택했던 날짜가 시작일이 됩니다. 기존 항목은 **⋯ → 날짜 · 기간**에서 바꿀 수 있습니다.

- 생성 예시 `POST /api/todo`에 `{"content":"자료 준비","startDate":"2028-02-28","dueDate":"2028-03-01"}`을 보냅니다. 수정 시에는 `PATCH /api/todo/{id}/due-date`에 두 날짜를 함께 보냅니다. 종료일은 시작일과 같거나 늦어야 하며 반복과 함께 지정할 수 없습니다.
- 두 날짜를 포함해 하나의 할 일로 저장합니다. 기간 중에는 `TODAY`, 시작 전에는 `UPCOMING`, 종료일 다음 날부터는 `OVERDUE`에 표시합니다. 미완료 마감 알림은 종료일에 한 번만 보냅니다.
- 달력은 조회 월에 포함된 날짜마다 같은 항목 링크와 전체 기간(`startDate`, `endDate`)을 반환합니다. 주간 보기와 월간 전체 목록에는 한 번만 표시합니다. 완료와 완료 취소는 기간 전체에 적용하며 회고는 실제 완료일에 한 건으로 집계합니다.

MySQL 스키마를 수동으로 관리하는 환경은 배포 전에 [시작일 마이그레이션](../src/main/resources/db/mysql/V20261225_04__todo_start_date.sql)을 적용합니다. 기존 행은 `start_date`가 `NULL`로 유지됩니다.

## 반복 할 일

웹과 Android·iOS에서 첫 마감일과 반복 주기를 함께 선택합니다. 매주는 첫 마감일의 요일을 따릅니다. 첫 회차는 등록 즉시 목록에 보이며, 이후 회차는 해당 마감일에 생성됩니다. 각 회차는 별도로 수정·완료·삭제할 수 있고, 완료한 주의 회고에 표시됩니다. 게시글이나 채팅에서 등록한 경우 원문 링크도 이어집니다.

- `POST /api/todo/series`에 `{"content":"독서 회고","dueDate":"2026-12-13","frequency":"WEEKLY"}`를 보냅니다. 매일 반복은 `DAILY`입니다. 응답의 `todo.seriesId`로 반복 일정을 식별합니다.
- `DELETE /api/todo/series/{seriesId}`로 본인의 반복을 중단합니다. 이미 생성된 회차와 완료 기록은 보관됩니다.
- 서버 재시작 후에는 누락된 회차를 오래된 날짜부터 생성합니다. 마감 알림은 서버 날짜 기준 당일 미완료 회차에 한 번 발송합니다. 이미 지난 날짜를 첫 마감일로 선택한 경우 첫 회차는 저장하고 다음 반복은 등록일 이후부터 적용합니다.

MySQL 스키마를 수동으로 관리하는 환경은 새 서버를 시작하기 전에 [반복 할 일 마이그레이션](../src/main/resources/db/mysql/V20261212_03__recurring_todos.sql)을 적용합니다. 기존 항목은 일회성 할 일로 유지됩니다.

## 마감일 알림

미완료 항목의 마감일이 오늘이면 소유자에게 사이트 알림이 한 번 생성됩니다. 날짜는 목록의 `오늘` 필터와 같은 서버 날짜를 사용합니다. 약 1분마다 확인하므로 당일에 추가하거나 마감일을 오늘로 바꾼 항목도 알림을 받습니다. 알림을 누르면 `/todo`로 이동합니다.

`ddl-auto=update`는 기존 `todo`에 nullable 컬럼과 인덱스를 추가합니다. 스키마를 수동으로 관리한다면 컬럼과 인덱스가 없는 경우에 각각 추가합니다.

```sql
ALTER TABLE todo ADD COLUMN due_notified_on DATE NULL;
CREATE INDEX idx_todo_due_notification ON todo (due_date, completed, id);
```

## 기존 To-do의 완료 시각과 마감일 추가

`ddl-auto=update` 환경에서는 새 컬럼과 인덱스가 생성됩니다. 수동 관리 환경에서는 아래 컬럼·인덱스가 없는 경우에만 각각 추가합니다. 아래의 과거 일기 테이블 전환 작업을 다시 실행할 필요는 없습니다.

```sql
ALTER TABLE todo ADD COLUMN completed_at DATETIME(6) NULL;
CREATE INDEX idx_todo_member_completed_at ON todo (member_id, completed, completed_at, id);
ALTER TABLE todo ADD COLUMN due_date DATE NULL;
CREATE INDEX idx_todo_member_due_date ON todo (member_id, completed, due_date, id);
```

기존 완료 항목은 정확한 완료 시각을 기록하지 않았으므로 복원할 수 없습니다. 기존 수정 시각으로 보완하려면 컬럼 추가 후 아래 SQL을 한 번 실행합니다. 이미 완료 시각이 있는 항목은 바꾸지 않습니다. 보완하지 않은 기존 항목은 완료 구역 마지막에 표시됩니다. 이 SQL은 자동 실행되지 않습니다.

```sql
UPDATE todo
SET completed_at = COALESCE(update_time, register_time, CURRENT_TIMESTAMP(6))
WHERE completed = TRUE AND completed_at IS NULL;
```

## 일기 안의 할 일을 사용하던 버전에서 전환

이 문서의 SQL은 자동 실행되지 않습니다. Flyway나 시작 시 데이터 삭제 작업을 추가하지 않았습니다.

1. 새 코드를 빌드해 준비한 뒤 이전 애플리케이션을 중지합니다.
2. 적용 대상 DB가 맞는지 확인하고, 필요하면 백업합니다. 아래 `DROP TABLE`은 **기존 일기의 모든 할 일**을 삭제하며, 백업 없이는 복구할 수 없습니다. 일기 본문·이미지와 새 `todo` 데이터는 삭제하지 않습니다.
3. 새 테이블을 생성한 후, 더 이상 사용하지 않는 `diary_todo` 테이블을 삭제합니다. 기존 테이블을 남기면 `diary_id` 외래 키가 일기 삭제를 방해할 수 있으므로 이전 환경에서는 이 단계가 필요합니다.
4. 새 애플리케이션을 시작하고 본인 계정으로 작성·완료·삭제 및 일기 저장을 확인합니다.

MySQL용 SQL (먼저 `SELECT DATABASE()` 결과를 확인):

```sql
SELECT DATABASE();

CREATE TABLE IF NOT EXISTS todo (
    id BIGINT NOT NULL AUTO_INCREMENT,
    member_id BIGINT NOT NULL,
    content VARCHAR(255) NOT NULL,
    completed BIT NOT NULL,
    completed_at DATETIME(6) NULL,
    due_date DATE NULL,
    register_time DATETIME(6) NULL,
    update_time DATETIME(6) NULL,
    PRIMARY KEY (id),
    INDEX idx_todo_member_id (member_id, id),
    INDEX idx_todo_member_completed_id (member_id, completed, id),
    INDEX idx_todo_member_completed_at (member_id, completed, completed_at, id),
    INDEX idx_todo_member_due_date (member_id, completed, due_date, id),
    CONSTRAINT fk_todo_member FOREIGN KEY (member_id) REFERENCES member (member_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 사용자 승인 범위: 기존 일기에 속해 있던 할 일만 삭제.
DROP TABLE IF EXISTS diary_todo;
```

새 DB에서는 JPA 스키마 생성 설정을 사용할 수 있습니다. 기존 DB는 위 전환을 먼저 실행해야 하며, 실행한 뒤 옛 애플리케이션 버전으로 되돌리면 옛 할 일 기능은 복원되지 않습니다. 서버 DB에는 이 개발 작업 중 변경을 실행하지 않았습니다.
