# 모바일 연동과 백업 복원

## 배포 순서

기존 MySQL을 Flyway로 전환할 때는 [스키마 이력 관리](schema-migrations.md)를 먼저 확인합니다. 이력 등록 뒤에는 아래의 수동 적용 안내와 중복 실행하지 않습니다.

스키마를 수동 관리하는 MySQL은 `src/main/resources/db/mysql/`의 `V20261209_01`부터 `V20261209_05`까지 차례대로 적용합니다. 서버를 배포한 뒤 Android·iOS 앱을 업데이트합니다. 이 업데이트 이후 새로 로그인한 기기부터 로그인 기기 목록에서 조회하고 로그아웃할 수 있습니다.

## 서버 기능 조회

[모바일 API 명세](mobile.openapi.json)는 기능 키별 HTTP 메서드, 경로, 쿼리 파라미터와 주요 조회 응답 예시를 정의합니다. `./gradlew test`가 실제 Spring 매핑, 응답 및 기능 키를 대조합니다. 변경할 때는 앱의 `shared/src/androidHostTest/resources/mobile.openapi.json`도 동기화합니다. 두 저장소가 나란히 있으면 앱 호스트 테스트가 두 명세를 직접 비교합니다.

`GET /api/mobile/capabilities`는 서버가 지원하는 기능 키를 `features` 배열에 담아 반환합니다. 모바일 로그인 응답의 `member.features`와 `GET /api/mobile/auth/me`에서도 같은 값을 제공합니다. Android·iOS 앱은 이 정보를 최대 5분간 캐시합니다. 이전 서버의 로그인 응답에 이 필드가 없으면 북마크와 주간 회고 등은 처음부터 기존 웹 경로로 조회합니다.

| 기능 키 | 앱에서 사용하는 경로 |
| --- | --- |
| `bookmarks`, `weekReview` | `/api/mobile/bookmarks`, `/api/mobile/week` |
| `collectionTotal`, `memberContact`, `transferRecipients` | `/api/mobile/collection/total`, `/api/mobile/contact`, `/api/mobile/transfer/recipients` |
| `adminChatRooms` | 관리자 전용 `GET /api/admin/chat/rooms` |
| `adminRoomPages` | `GET /api/admin/chat/rooms?query=검색어&page=0` |
| `profileInfo` | `GET /api/mobile/profile`에서 내 통계 조회, 다른 회원은 `email`로 지정 |
| `rooftopCount` | `GET /api/mobile/rooftop/count` |
| `boardMatches` | `GET /api/mobile/board/matches`의 `query`, `savedOnly`, `group`, `page` |
| `deviceSessions` | `GET /api/member/devices`, `DELETE /api/member/devices/{id}` |
| `pushPreferences` | `/api/mobile/push/preview`, `/api/mobile/push/rooms/{roomId}/mute` |
| `mobilePush` | `/api/mobile/push/devices/{id}`, `/api/mobile/push/notifications/{id}` |
| `chatReceipt` | `GET /api/chat/message/{id}/receipt?roomId=...` |
| `recurringTodos` | `POST /api/todo/series`, `DELETE /api/todo/series/{id}` |
| `bugReports` | 로그인 회원의 `POST /api/bug-reports` |
| `recommendedVideo` | 회원용 `GET /recommendation?embedded=true`, 관리자 설정 `/admin/recommendation` |
| `organizer` | 로그인 회원용 `/organizer`, `/api/organizer/**` |
| `memberStudio` | `/studio`, `/api/studio/**`, 옥상 활동과 실시간 대전 관전 |

앱은 서버가 알리지 않은 선택 기능을 요청하지 않습니다. 종료한 API는 명세의 `x-retired-operations`에 메서드·경로와 기존 기능 키를 함께 기록합니다. 같은 키를 사용하는 API가 남아 있으면 호환성 검사가 삭제를 거부합니다.

일기는 작성자만 조회·편집할 수 있습니다. 서버는 구버전 앱에서 보낸 공개 범위를 무시하고 기존 응답의 `visibility` 필드에는 항상 `PRIVATE`를 반환합니다.

서버가 `recommendedVideo`를 제공하면 Android·iOS 앱의 하단 **더보기**에 **추천 영상**이 표시됩니다. 영상이 한 편이면 바로 재생하고, 여러 편이면 12편씩 목록을 엽니다. 영상 선택(`id`)과 페이지 이동(`page`) 시에도 `embedded=true`를 유지해 앱 안에서 웹 하단 메뉴가 중복되지 않습니다. 설정은 **서비스 관리 → 관리 메뉴 → 관리자의 추천 영상 설정**에서 변경합니다.

전체 목록, 나중에 보기와 관리자 목록의 썸네일 오른쪽 아래에 영상 길이가 표시됩니다. 관리자가 **미리 보기**에서 영상 길이를 확인한 뒤 저장하면 모든 회원에게 같은 길이가 표시됩니다. 플레이어에 따라 재생 버튼을 눌러야 길이를 확인할 수 있습니다. 직접 입력할 때는 `3:25`, `1:02:03` 형식을 씁니다. 기존 영상도 **수정 → 미리 보기 → 수정 저장**으로 길이를 채울 수 있습니다.

길이가 비어 있으면 브라우저가 화면에 보이는 Vimeo 영상이나 동영상 파일의 메타데이터를 확인합니다. 플레이어에서 확인한 길이는 현재 탭에서 재사용합니다. 확인되지 않은 길이는 숨깁니다. 목록 조회나 관리자 미리 보기로 조회수가 늘어나지 않습니다.

YouTube 영상의 길이를 재생 전에 일괄 조회하려면 서버의 외부 설정에 `recommendation.youtube-api-key`를 지정합니다. [YouTube Data API의 videos.list](https://developers.google.com/youtube/v3/docs/videos/list)로 길이가 비어 있는 영상 ID만 페이지당 한 번에 조회합니다. 서버 메모리에 조회 결과는 12시간, 조회하지 못한 항목은 10분간 보관합니다. 키 없이도 관리자 입력과 플레이어를 통한 길이 확인은 작동합니다.

MySQL 스키마를 수동 관리한다면 [추천 영상 목록 SQL](../src/main/resources/db/mysql/V20261215_02__recommended_video_list.sql) 적용 후 [영상 길이 SQL](../src/main/resources/db/mysql/V20261217_02__recommended_video_duration.sql)을 적용합니다. `recommended_video.duration_seconds`는 기존 영상에서 비어 있을 수 있습니다.

추가된 기능 키가 있는 서버를 먼저 배포합니다. 지원 목록에 없는 프로필 통계, 옥상 접속자 수, 게시글 검색은 기존 웹 페이지로 조회합니다. 로그인 기기, 푸시 관련 설정과 전송 확인 요청은 해당 키가 있을 때만 사용합니다.

- 프로필 응답은 `followers`, `following`, `canTransfer`로 구성됩니다. 볼 수 없는 프로필은 403입니다. 옥상 접속자 수는 `count`로 제공합니다.
- 게시글 검색은 `group`, `hits`, `hasNext`를 가진 배열입니다. 특정 그룹의 다음 페이지를 가져올 때는 동일한 검색 조건과 `CONTENT`, `AUTHOR`, `COMMENT`, `REPLY` 중 한 값을 함께 보냅니다.
- 대화 검색 `GET /api/chat/messages/search`는 0부터 시작하는 `page`를 받고 페이지당 최대 50건을 배열로 돌려줍니다. `X-Has-Next: true`일 때만 다음 페이지를 요청합니다.
- 관리자 목록은 인자 없이 호출하면 기존 전체 목록을 유지합니다. `query` 또는 `page`를 보내면 방 이름 일부 또는 정확한 방 ID로 검색하고, 30건씩 `offset`과 `hasNext`를 함께 반환합니다.

관리자 목록의 `rooms`에는 `roomId`, `name`, `participantCount`가 들어갑니다. 웹 관리자 채팅 목록과 같은 쿼리로 최근 생성한 방부터 반환합니다. 로그인 전에는 401, 일반 회원에게는 403을 반환합니다.

댓글·답글 알림에서 원문을 열려면 서버 배포 전에 기존 MySQL에 `V20261212_02__notification_discussion_target.sql`을 적용합니다. 새 알림부터 댓글과 답글 ID를 저장합니다. 이전 알림은 게시글의 댓글 목록을 엽니다.

## 버그 신고

스키마를 수동 관리하는 MySQL에는 서버 배포 전에 [버그 신고 테이블 생성 SQL](../src/main/resources/db/mysql/V20261214_01__bug_reports.sql)을 적용합니다. 앱의 개인 설정에는 서버가 `bugReports`를 지원할 때만 버그 신고가 표시됩니다.

회원은 제목(`title`, 100자), 발생 화면(`screen`, 선택, 100자), 상세 내용(`description`, 2,000자)을 JSON으로 보냅니다. 서버는 로그인한 회원을 신고자로 기록하고 본문 없이 204를 반환합니다. 회원 탈퇴 시 해당 회원의 버그 신고도 삭제됩니다.

관리자는 알림이나 **관리 메뉴 → 서비스 운영 → 버그 신고**에서 `/admin/report/bugs`를 열어 최신순으로 20건씩 확인합니다. 알림에는 접수 번호만 포함됩니다. 버그 신고는 회원·게시글 신고와 별도로 저장하며 일반 회원의 내 신고 내역에는 표시되지 않습니다.

## 모바일 푸시

| 대상 | 서버 설정 |
| --- | --- |
| Android | `PUSH_FCM_PROJECT_ID`, `PUSH_FCM_CREDENTIALS_FILE` |
| iOS | `PUSH_APNS_TEAM_ID`, `PUSH_APNS_KEY_ID`, `PUSH_APNS_KEY_FILE`, `PUSH_APNS_TOPIC` |
| iOS 개발 환경 | `PUSH_APNS_SANDBOX=true` |

`PUSH_FCM_CREDENTIALS_FILE`은 보내기 권한이 있는 Google 서비스 계정 JSON 파일의 런타임 경로입니다. `PUSH_APNS_KEY_FILE`은 발급받은 APNs 서명 키의 런타임 경로입니다. Android 빌드에는 `studyFcmAppId`, `studyFcmApiKey`, `studyFcmSenderId`, `studyFcmProjectId` Gradle 속성을 지정합니다. iOS의 서명 프로파일과 `APS_ENVIRONMENT` 빌드 설정은 서버의 샌드박스 여부와 맞춥니다. [FCM 발송 API](https://firebase.google.com/docs/reference/fcm/rest/v1/projects.messages/send) · [APNs 발송 API](https://developer.apple.com/documentation/UserNotifications/sending-notification-requests-to-apns)

서버에서 설정이 갖춰진 플랫폼으로만 전송합니다. 채팅 메시지와 할 일 마감 알림을 대상으로 하며 잠금화면 알림의 기본값은 일반 문구입니다. 로그인 기기 화면에서 미리보기를 설정할 수 있고, 채팅 검색 화면에서 채팅방별 푸시를 음소거할 수 있습니다. 기기에서 알림을 누르면 서버가 로그인한 회원과 알림 소유자를 확인합니다.

## 백업 복원 검증

MySQL 도구가 설치된 환경에서 다음 명령은 별도의 임시 데이터 디렉터리와 Unix 소켓만 사용합니다. 샘플 DB를 덤프해 새 스키마로 복원하고, 일반 사진·동영상·유료 사진의 저장 경로와 복사 전후 파일의 SHA-256을 확인합니다.

```sh
python3 tools/recovery-drill/verify.py
```

실제 백업은 `mysqldump --single-transaction --no-tablespaces --set-gtid-purged=OFF --hex-blob`로 애플리케이션 스키마의 SQL 덤프를 생성합니다. `--databases` 없이 단일 스키마를 덤프합니다. 덤프에는 첨부 파일의 복호화 키가 포함되므로 접근을 제한합니다. 서비스 사진과 동영상이 저장된 S3 버킷을 읽기 전용 자격증명으로 로컬 디렉터리에 복사합니다. `private/board-video/`와 `private/paid-board/`를 포함해 버킷 내 객체 키의 디렉터리 구조를 유지합니다. 관리자 파일 버킷도 복원할 때는 해당 내보내기 경로를 `--admin-attachments`로 전달합니다.

```sh
python3 tools/recovery-drill/verify.py --dump /path/to/study.sql.gz --attachments /path/to/s3-export
```

복원 시험은 DB가 참조하는 파일의 유무와 복사 전후의 체크섬을 확인합니다. 암호화된 게시글 첨부 파일은 `board_img.photo_key`가 32바이트인지도 확인합니다. 키의 길이만으로 복호화 성공을 보장할 수 없으므로 복원한 환경에서 표본 영상과 유료 사진을 직접 열어 봅니다. 운영과 같은 버전의 MySQL에서도 정기적으로 실행하고 복원 소요 시간과 누락 파일 여부를 기록합니다. [AWS 복구 검증](https://docs.aws.amazon.com/wellarchitected/latest/reliability-pillar/rel_backing_up_data_periodic_recovery_testing_data.html)

## 일정과 보관함 운영

기존 서버는 Flyway로 미적용 버전을 순서대로 반영합니다. `V20261217_03__organizer.sql`은 예약 발송, 메모 휴지통, 방 설정, 알림과 투표 연결 정보를 추가합니다. `V20261217_10__member_studio.sql`에는 정원과 퀘스트에 사용하는 보관함이 포함됩니다. 서버를 먼저 배포하고 `/api/mobile/auth/me`의 기능 목록을 확인한 뒤 앱을 배포합니다. 배포 전에는 두 프로젝트의 모바일 명세를 맞추고 서버에서 `python3 tools/check_mobile_contract.py`, `./gradlew test jsTest`를 실행합니다.

- 날짜와 시간은 한국 시간 기준입니다. `/api/organizer/**` 변경 요청은 JSON 본문과 `X-Study-Action: 1` 헤더를 사용하며 사용자 정보는 로그인 세션에서 읽습니다. 푸시 동작은 로그인 회원에게 발급한 미확인 알림과 대상 항목을 다시 검증합니다.
- 방 관리에서 전송을 최대 1년 뒤까지 예약할 수 있습니다. 계정별 최대 100건이고 15초 주기로 대기 중인 건을 확인합니다. 보내기 직전에 참여 여부와 기존 메시지 정책을 확인하며 일시적인 실패는 같은 메시지 ID로 총 5회까지 시도합니다. 최종 실패는 예약 목록에서 확인하고 지울 수 있습니다.
- 메모를 삭제하면 삭제 직전 내용과 색상, 고정 여부를 30일 동안 보관합니다. 복원 시 새 메모가 생기며 과거 편집 이력과 공유 권한은 복구되지 않습니다. 만료된 항목은 조회와 복원에서 제외하고 정기 작업으로 지웁니다.
- 옥상에서 대전과 관전, 단체 사진, 정원과 집중, 상영회를 사용할 수 있습니다. 보유한 장식과 칭호는 유지됩니다. 관전은 현재 옥상에 있는 회원에게 공개된 턴만 2초마다 전송합니다.
- 이전 앱의 호환성을 위해 영상 좋아요·댓글·재생목록, 옥상 시즌·상점·낚시·보스, 홈 배치 설정 API와 저장 기록을 유지합니다. 현재 홈은 기존 배치 설정과 관계없이 주요 일정과 최근 활동만 표시합니다.
- `/admin/service-review`에서 배포 정보, 제공업체별 푸시 요청 결과, 당일 이용자와 전일 이용자 중 재방문한 비율, 계좌 대사 결과를 확인합니다. 푸시 수치는 제공업체의 요청 처리 결과입니다. 이용 통계는 현재 프로세스의 최근 14일 이내이며 푸시 집계와 함께 재기동 시 초기화됩니다.
- 대사는 최초 화면 조회 및 매일 03시 10분에 기초 잔액 0원을 가정하고 입출금과 수수료, 취소 원거래와 반대 거래를 합산합니다. 계좌 잔액은 변경하지 않습니다. 과거 이력이 불완전한 계좌는 별도 확인이 필요합니다.
