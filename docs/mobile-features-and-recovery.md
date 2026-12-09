# 모바일 연동과 백업 복원

## 배포 순서

스키마를 수동 관리하는 MySQL은 `src/main/resources/db/mysql/`의 `V20261209_01`부터 `V20261209_05`까지 차례대로 적용합니다. 서버를 배포한 뒤 Android·iOS 앱을 업데이트합니다. 이 업데이트 이후 새로 로그인한 기기부터 로그인 기기 목록에서 조회하고 로그아웃할 수 있습니다.

앱은 `/api/mobile/bookmarks`와 `/api/mobile/week`에서 저장 게시글과 주간 회고를 조회합니다. 서버가 이전 버전이면 앱은 기존 HTML 경로를 사용합니다.

## 모바일 푸시

| 대상 | 서버 설정 |
| --- | --- |
| Android | `PUSH_FCM_PROJECT_ID`, `PUSH_FCM_CREDENTIALS_FILE` |
| iOS | `PUSH_APNS_TEAM_ID`, `PUSH_APNS_KEY_ID`, `PUSH_APNS_KEY_FILE`, `PUSH_APNS_TOPIC` |
| iOS 개발 환경 | `PUSH_APNS_SANDBOX=true` |

`PUSH_FCM_CREDENTIALS_FILE`은 보내기 권한이 있는 Google 서비스 계정 JSON 파일의 런타임 경로입니다. `PUSH_APNS_KEY_FILE`은 발급받은 APNs 서명 키의 런타임 경로입니다. Android 빌드에는 `studyFcmAppId`, `studyFcmApiKey`, `studyFcmSenderId`, `studyFcmProjectId` Gradle 속성을 지정합니다. iOS의 서명 프로파일과 `APS_ENVIRONMENT` 빌드 설정은 서버의 샌드박스 여부와 맞춥니다. [FCM 발송 API](https://firebase.google.com/docs/reference/fcm/rest/v1/projects.messages/send) · [APNs 발송 API](https://developer.apple.com/documentation/UserNotifications/sending-notification-requests-to-apns)

서버에서 설정이 갖춰진 플랫폼으로만 전송합니다. 채팅 메시지와 할 일 마감 알림을 대상으로 하며 잠금화면 알림의 기본값은 일반 문구입니다. 로그인 기기 화면에서 미리보기를 설정할 수 있고, 채팅 검색 화면에서 채팅방별 푸시를 음소거할 수 있습니다. 기기에서 알림을 누르면 서버가 로그인한 회원과 알림 소유자를 확인합니다.

## 백업 복원 검증

MySQL 도구가 설치된 환경에서 다음 명령은 별도의 임시 데이터 디렉터리와 Unix 소켓만 사용합니다. 샘플 DB를 덤프해 새 스키마로 복원하고, 첨부 파일의 SHA-256과 게시글의 이미지 객체 키를 검증합니다.

```sh
python3 tools/recovery-drill/verify.py
```

실제 백업은 `mysqldump --single-transaction --no-tablespaces --set-gtid-purged=OFF`로 애플리케이션 스키마의 SQL 덤프를 생성합니다. `--databases` 없이 단일 스키마를 덤프합니다. 서비스 이미지가 저장된 S3 버킷을 읽기 전용 자격증명으로 로컬 디렉터리에 복사합니다. 버킷 내 객체 키의 디렉터리 구조를 유지합니다. 관리자 파일 버킷도 복원할 때는 해당 내보내기 경로를 `--admin-attachments`로 전달합니다.

```sh
python3 tools/recovery-drill/verify.py --dump /path/to/study.sql.gz --attachments /path/to/s3-export
```

복원 시험은 이미지 객체의 유무와 복사한 파일의 체크섬을 확인합니다. 운영과 같은 버전의 MySQL에서도 정기적으로 실행하고 복원 소요 시간과 누락 파일 여부를 기록합니다. [AWS 복구 검증](https://docs.aws.amazon.com/wellarchitected/latest/reliability-pillar/rel_backing_up_data_periodic_recovery_testing_data.html)
