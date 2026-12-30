# 보안 변경과 배포 점검

2026년 12월 25일 · 서버와 KwanwooApp의 로그인 및 거래 보호

## 배포 순서

1. **관리자 메일 수신과 앱 버전을 먼저 확인한다.** 최초 발급 전에는 가입 이메일 인증이 필요하다. 해당 주소의 수신 상태와 SMTP 발신, Redis 저장을 확인하고 관리자용 Android·iOS·macOS 앱을 먼저 업데이트한다. 복구 코드 입력을 지원하지 않는 앱은 웹에서 복구한다.
2. **서버 교체 전에 세 테이블을 준비한다.** [기존 MySQL 배포 절차](schema-migrations.md)에 따라 이력을 확인한 뒤 `./gradlew migrateDatabase validateMigrations`로 [관리자 복구 코드](../src/main/resources/db/mysql/V20261225_01__admin_recovery_codes.sql), [보안 메일](../src/main/resources/db/mysql/V20261225_02__security_mail.sql), [관리자 인증 앱](../src/main/resources/db/mysql/V20261225_03__admin_authenticator.sql) 중 미적용분을 순서대로 적용한다. 서버 시작 시 Flyway가 자동 실행되지 않는다. 스케줄러(`spring.study.scheduling.enabled`, 기본 켜짐)가 메일 발송과 만료 처리를 담당한다.
3. **EC2 역할로 S3 접근을 확인한다.** 운영 Compose는 `STUDY_S3_INSTANCE_PROFILE_ONLY=true`로 인스턴스 프로필만 사용한다. 별도 실행 방식이라면 역할 연결을 확인한 뒤 같은 환경 변수를 적용한다. 자격 증명을 로그에 출력하지 않는다.
   - 컨테이너에서 역할을 읽지 못하면 EC2에 연결한 역할과 [IMDSv2 메타데이터 접근 및 응답 홉 제한](https://docs.aws.amazon.com/AWSEC2/latest/UserGuide/instancedata-data-retrieval.html)을 점검한다. S3가 `AccessDenied`를 반환하면 이미지 버킷의 `s3:PutObject` 권한과 버킷 정책을 확인한다.
   - 역할 전용 모드를 사용하지 않는 기존 배포에서는 [AWS SDK 2.x 기본 자격 증명 체인](https://docs.aws.amazon.com/sdk-for-java/latest/developer-guide/credentials-chain.html)이 자격 증명을 찾지 못한 경우에만 외부 설정의 `cloud.aws.credentials.accessKey`와 `cloud.aws.credentials.secretKey`를 함께 사용한다. 키를 저장소나 이미지에 넣지 않는다.
4. **서버·템플릿·정적 파일을 함께 교체한다.** 운영 HTTPS에서 `security.jwt.secure-cookie=true`를 유지한다. 서버 간 Redis와 JWT 설정을 일치시키고 구버전 서버가 관리자 토큰을 계속 받지 않도록 전환한다. 교체 중 진행하던 관리자 로그인과 비밀번호 변경 인증은 처음부터 다시 시작한다. 구버전 서버가 남아 있는 동안에는 인증 앱 등록을 열지 않는다. 기존 관리자 토큰과 세션 ID가 없는 구형 토큰은 재로그인이 필요하다. 재로그인 전에 열어 둔 화면에서 403이 발생하면 새로고침한다.
5. **동작을 확인하고 관리자마다 복구 코드를 발급한다.** 일반 회원의 로그인, 관리자 메일 인증, 계좌 변경 요청, 앱 재시작 후 갱신과 웹 로그아웃을 확인한다. 테스트 계정 비밀번호를 바꿔 기존 두 기기의 세션 종료와 다른 계정의 로그인 유지를 확인한다. 일반 이미지 등록·조회·삭제, 유료 사진 구매자 열람, [비공개 관리자 버킷](admin-file-storage.md)의 버전 지정 다운로드도 확인한다. 기존 키를 사용하던 다른 배포가 없는지 확인한 뒤 불필요한 장기 키를 폐기한다.

## 관리자 계정 복구

1. **평소에 준비한다.** 웹에서 관리자 로그인 후 **관리 메뉴 → 관리자 인증과 복구 코드**(`/admin/recovery-codes`)를 연다. 코드 발급·폐기와 인증 앱 설정 변경은 새 관리자 로그인 후 10분 안에만 가능하다. 토큰 갱신은 이 시간을 연장하지 않는다. 상태 조회에는 시간 제한이 없다. 본인 계정의 코드 10개를 발급하고 인쇄하거나 암호 관리자에 보관한다. 원문은 발급 직후에만 표시한다. 다시 열면 남은 개수, 발급 시각과 마지막 사용 시각만 보인다. 원문을 저장하지 못했거나 노출이 의심되면 재발급한다. 재발급과 전체 폐기는 이전 묶음을 즉시 무효화한다.
2. **메일이나 인증 앱을 사용할 수 없을 때 사용한다.** 웹이나 앱에서 비밀번호 또는 소셜 로그인 후 **복구 코드 사용**을 선택한다. 발송 한도나 재발송 대기 시간, 메일 발송 실패, 수신 주소 차단으로 인증 메일을 보낼 수 없을 때 남은 코드가 있다면 복구 입력란을 바로 표시한다. 최신 로그인 요청에서 5분 안에 코드 하나를 입력한다. 32자이며 대소문자와 하이픈 유무를 구분하지 않는다. 관리자 로그인에서 이메일 인증번호, 인증 앱 번호, 복구 코드의 오입력은 웹과 앱을 합쳐 계정별로 5분간 5회까지 허용한다. 새 로그인 요청을 시작해도 오입력 기록은 유지된다.
3. **복구 후 점검한다.** 사용한 코드 한 개와 해당 계정의 기존 웹·앱 세션 및 진행 중인 비밀번호 인증을 무효화하고 새 세션을 발급한다. 다른 회원의 로그인은 유지한다. 웹에서 남은 코드를 확인하고 부족하면 재발급한다. 메일 수신 문제는 별도로 해결한다. 비밀번호를 변경·재설정하거나 관리자 권한을 해제하면 남은 코드가 폐기된다.

복구 코드는 관리자 로그인 시 이메일 또는 인증 앱의 인증번호를 대체한다. 비밀번호와 소셜 로그인 모두 사용할 수 없거나 계정 자체가 정지된 경우에는 사용할 수 없다. 이메일 인증 사용자가 사전 발급한 코드도 없고 최근 관리자 로그인도 없다면 먼저 가입 메일 수신을 복구해야 한다. 관리자 이메일, 비밀번호, 차단 정책은 자동으로 바꾸지 않는다.

각 코드는 128비트 난수이며 DB에는 회원별로 구분한 SHA-256 해시와 시각만 저장한다. 발급·폐기·사용 성공 시 작업 기록을 남기고 보안 알림 메일을 보낸다. 코드 원문은 기록하거나 메일로 보내지 않는다. 메일 장애 시 알림은 도착하지 않을 수 있다. DB를 과거 백업으로 복원하면 당시 유효했던 코드가 다시 유효해질 수 있으므로 서비스 재개 전 관리자별 코드 폐기 및 재발급을 점검한다. [NIST 계정 복구 지침](https://pages.nist.gov/800-63-4/sp800-63b.html)

## 관리자 인증 앱 등록과 해제

- **기본 설정**은 가입 이메일 인증이다. 선택 기능을 열려면 서버 전체를 업데이트한 뒤 운영 비밀 저장소에 전용 32바이트 난수의 Base64 값을 한 번 만들어 보관한다. 생성 예시는 `openssl rand -base64 32`다. 모든 서버에 같은 값을 `STUDY_ADMIN_TOTP_KEY`로 주입하고 재시작한다. Spring 설정명은 `security.admin.totp-key`다. 키를 저장소, 배포 로그나 DB 백업과 같은 위치에 보관하지 않는다.
- **등록**은 웹의 **관리자 인증과 복구 코드**에서 진행한다. 복구 코드가 한 개 이상 남아 있어야 한다. 인증 앱에서 설정 키 직접 입력을 선택하고 시간 기준, 6자리, 30초로 등록한다. 설정 키는 5분간 같은 로그인 세션에서만 확인할 수 있다. 앱에 나온 번호를 입력하면 등록되고 모든 세션이 종료된다. 다음 로그인에서는 인증 화면을 유지하고 앱에 새 번호가 나타나면 입력한다. 인증 앱으로 로그인할 때는 이메일 발송·확인 한도를 사용하지 않는다. 인증 성공과 이미 사용한 것으로 확인된 앱 번호는 오입력으로 집계하지 않는다. 서버와 기기의 시계 동기화를 유지한다. [RFC 6238](https://www.rfc-editor.org/rfc/rfc6238.html)에 따라 앞뒤 한 구간을 허용하고 사용한 구간은 다시 허용하지 않는다.
- **기기 분실** 시 미리 보관한 코드로 로그인하고 웹에서 인증 앱을 해제한다. 해제하면 모든 세션이 끝나고 다음 로그인부터 이메일 인증을 사용한다. 번호 생성용 비밀값은 회원별로 연결해 AES-256-GCM으로 암호화하며 등록 대기 중인 Redis에도 암호문만 저장한다. 등록 키, 인증번호, 복구 코드는 로그에 기록하지 않는다. [OWASP 다중 인증 지침](https://cheatsheetseries.owasp.org/cheatsheets/Multifactor_Authentication_Cheat_Sheet.html)
- **운영 키 관리** 시 백업한 키를 유지한다. 키가 누락되거나 달라져도 등록된 관리자가 이메일 인증으로 자동 전환되지 않는다. 원래 키를 복원하거나 보관한 복구 코드로 로그인해 해제해야 한다. 앱 등록 중에는 구버전 서버로 되돌리지 않는다. 비밀번호 변경·재설정은 복구 코드를 폐기하지만 인증 앱 등록은 유지한다. 관리자 권한을 회수하면 등록도 삭제한다. 인증 앱과 복구 코드를 모두 잃으면 셀프 복구가 불가능하다.

## 적용한 인증 정책

- **관리자 로그인**은 웹·앱의 비밀번호 및 소셜 로그인에 공통으로 적용한다. 1차 확인 후 HTTP 202와 `verificationRequired=true`를 반환한다. 이 단계에서 새 로그인 세션은 발급하지 않는다. 웹은 HttpOnly 쿠키와 `POST /api/member/admin-login`의 `code`를 사용한다. 앱은 `emailSent`, `authenticator`, `recoveryAvailable`로 입력 방법을 표시하고 응답의 `challenge`와 문자열 `code`를 `POST /api/mobile/auth/admin-login`으로 전송한다. 성공하면 기존 로그인 성공 응답을 받는다. 인증번호, 챌린지, 인증 쿠키는 로그에 남기지 않는다.
- 관리자 이메일 인증번호는 6자리이며 유효 시간은 5분이다. 5회 오입력하면 해당 코드가 만료된다. 다시 로그인하여 발급받을 때 최소 60초 간격을 둔다.
- **관리자 재인증**은 회원 차단·강제 탈퇴, 신고를 통한 일시 정지·영구 차단, IP·이메일 영구 차단, 관리자 파일 다운로드와 복구 수단 변경에 적용한다. 로그인 시 추가 인증을 마친 뒤 10분이 지나면 서버가 HTTP 403과 `ADMIN_RELOGIN_REQUIRED`를 반환한다. 브라우저에서 직접 링크를 열거나 양식을 제출하면 재로그인 안내를 표시한다. 로그아웃 후 다시 로그인해 작업을 재시도한다. 토큰을 갱신해도 인증 시각은 바뀌지 않는다. 파일 목록 조회 및 업로드와 신고 검토에는 이 시간 제한을 적용하지 않는다.
- **API 접근 제어**는 [ApiSecurityConfig](../src/main/java/spring/study/member/config/ApiSecurityConfig.java)가 HTTP 메서드와 경로로 공개 요청을 구분한다. 로그인·추가 인증·갱신·로그아웃, 회원가입·계정 복구, 비로그인 상소 접수 및 인증, 앱 기능 확인, 웹 CSRF 토큰 발급에 필요한 요청을 허용한다. 나머지 `/api/**`는 로그인, `/api/admin/**`는 관리자 권한을 요구한다. 결제·메모·스튜디오와 일부 관리자 기능에는 전용 필터 체인이 먼저 적용된다. 회원별 데이터 접근 권한은 각 기능에서도 확인한다.
- **로그인 시도 제한**은 웹·앱과 접속 IP를 합쳐 계정별로 적용한다. 15분 안에 연속 5회 실패하면 마지막 실패부터 15분간 비밀번호 로그인을 제한한다. 비밀번호가 맞으면 실패 횟수가 초기화된다. 비밀번호 복구가 완료되면 계정 잠금도 해제된다. [다중 접속과 IP별 제한](access-protection.md#3-공격-제한과-정상-접속-보호)을 참고한다.
- **비밀번호**는 가입·변경·복구 시 15자 이상이며 BCrypt 입력 한도에 맞춰 UTF-8 72바이트 이하로 제한한다. 이메일과 같은 값, 일부 흔한 문자열과 반복 패턴을 차단한다. 기존 비밀번호 로그인은 유지한다. 변경 시 회원 잠금과 세션 삭제를 같은 DB 트랜잭션에서 수행한다. 남아 있는 복구·변경·관리자 인증 코드도 무효화한다. 인증번호 발급·확인과 변경 승인 사용에는 동일한 로그인 세션이 필요하다. 승인은 10분간 한 번만 사용할 수 있다. 연결 종료는 커밋 후 처리한다.
- 가입·비밀번호 찾기·변경·비로그인 상소는 코드별로 5회 오입력 시 주소와 용도별로 5분, 15분, 최대 60분간 인증을 제한한다. 마지막 제한부터 24시간이 지나면 단계가 초기화된다. 제한 응답은 HTTP 429와 `Retry-After`를 포함한다. 수신 주소 거부·영구 반송은 인증 메일 발송을 24시간 중지한다. 기존 DB의 영구 차단은 수동·자동 구분이 없어 일괄 해제하지 않는다. 관리자 로그인과 결제 승인에는 별도의 횟수 제한이 적용된다.
- **새 기기 안내**는 브라우저 쿠키 또는 앱 설치 식별자 `X-Study-Device`에 기반한다. Redis에 회원·기기 조합의 해시를 180일 저장한다. 첫 로그인, 쿠키 삭제 및 재설치 시 알림이 올 수 있다. 설치 식별자가 없는 구버전 앱은 같은 유형의 안내를 15분간 묶는다. 기기 표시는 로그인 허용이나 차단에 쓰지 않는다. 알림 메일 전송 실패는 이미 완료한 로그인을 취소하지 않는다.
- **웹 요청**은 `GET /api/member/csrf` 응답의 `token`을 `X-Study-CSRF`에 담는다. 웹 로그인·관리자 코드 확인, 로그인 쿠키를 동반한 일반 API·관리자 변경 요청에 적용한다. 결제·메모 등 별도 보호 경로는 기존 토큰도 유지한다. 검증된 앱 Bearer 요청은 웹 공통 토큰 없이 처리한다. 웹 로그아웃은 `POST /api/member/logout`이다.
- **토큰 갱신**은 앱에서 매번, 웹에서 만료까지 하루 이하일 때 교체한다. 이미 사용된 토큰의 재요청은 거절한다. 동시 요청을 고려해 교체 직후 15초 동안은 새 세션을 유지한다. 이후 사용된 토큰을 다시 제출하면 그 기기의 현재 세션을 종료한다. 앱은 갱신 요청을 직렬화하고 교체된 토큰을 저장해야 한다. 새 토큰 응답이 유실되면 다시 로그인해야 할 수 있다.
- **이미지**는 JPEG·PNG·GIF의 확장자와 실제 형식, 디코딩 가능 여부, 파일당 100 MiB와 4,800만 화소, 한 변 16,384픽셀을 검사한다. GIF는 최대 300프레임과 누적 1억 화소까지 허용한다. 프록시나 서블릿의 업로드 한도는 별도로 적용된다.
- **게시글 동영상**은 MP4·MOV의 파일 구조, 영상 트랙과 샘플 위치를 검사한다. 일반적인 위치·기기 메타데이터를 제거하지만 영상 프레임·오디오·별도 센서 트랙에 포함된 정보까지 지우지는 않는다. 파일마다 발급한 키를 기존 `photo_key`에 저장하고 512 KiB 단위로 인증 암호화한다. 열람 요청마다 공개 범위와 구매 권한을 확인한 뒤 해당 구간을 복호화한다. 버킷과 DB를 함께 백업한다.
- **개인정보**는 활성 로그인 이메일·IP와 미확인 장애 목록 API의 IP를 마스킹한다. 관리자 웹 장애 로그에서는 보존 중인 IP 전체를 표시한다. 기본 설정에서는 관리자가 **지역 조회**를 누를 때 캐시에 없는 공인 IP를 외부 서비스로 전송한다. `ip-location.external-enabled`로 차단된 접속의 자동 조회와 관리자 수동 조회를 함께 설정할 수 있다. 수동 조회에는 `ip-location.incident-lookup-enabled`가 우선한다. 현재 접속 경로의 원문은 [관리자 진단 화면](access-protection.md)에서 확인한다.

## 추가 보호 기능과 운영 설정

### 거래 승인

모의 계좌에서 한 건에 `security.payment.approval-amount`원 이상 보낼 때 가입 이메일의 승인번호를 확인한다. 기본값은 100000이다. 계좌 이체, 유료 게시글 구매, 후원, 더치페이 납부, 템플릿 구매·환불 승인에 적용한다. 후원 계좌 설정·교체·해제와 템플릿 판매 정산 계좌 지정·교체는 금액에 관계없이 확인한다. 같은 계좌를 그대로 사용하거나 판매만 일시 정지하면 추가 인증이 없다. 기기 식별값으로 승인을 생략하지 않는다. 관리자 로그인 정책은 그대로 유지한다.

1. 먼저 Android·iOS 앱과 웹 정적 파일을 갱신한다. 구버전 앱은 승인이 필요한 거래를 완료할 수 없다. 구버전 서버가 남아 있으면 거래 승인 정책이 일관되게 적용되지 않으므로 모든 인스턴스를 교체한다.
2. 서버는 소유자와 잔액 등 거래 조건을 확인하고 승인 전 트랜잭션을 롤백한다. 잠금을 해제한 뒤 메일을 보내고 HTTP 428과 `code=PAYMENT_APPROVAL`을 반환한다. 사용자에게 거래 내역을 표시한다. 수취인이나 금액이 메일 내용과 다르면 취소한다.
3. 사용자가 직접 승인하면 같은 경로, 본문, 요청 번호와 CSRF 토큰을 사용하고 `X-Study-Payment-Code` 헤더에 6자리 코드를 넣는다. 서버는 로그인 세션과 출금·입금 계좌, 금액, 거래 대상 등을 다시 대조한 뒤 코드를 한 번만 소비한다. 인증번호를 로그나 기기 저장소에 기록하지 않는다. [OWASP 거래 승인 지침](https://cheatsheetseries.owasp.org/cheatsheets/Transaction_Authorization_Cheat_Sheet.html)
4. 유효 시간은 5분이다. 발급과 검증에 각각 계정별 5분당 5회 제한이 있으며 5회 오입력한 코드는 만료된다. 발급 간격은 60초이고 새 번호 발급 시 이전 번호는 만료된다. 회원의 이체·결제 통합 한도는 분당 3회다. 인증이 필요한 거래는 번호 검증을 통과한 뒤 출금 직전에 한 번만 집계한다. 이때 한도가 소진되어 있으면 승인번호도 다시 받아야 한다. 일반 요청 제한은 매 요청에 적용한다. 앱은 입력 도중 토큰이 갱신되어도 같은 세션에서만 새 토큰으로 거래를 제출한다. 메일이나 Redis를 사용할 수 없으면 거래가 완료되지 않는다. 결과 응답을 놓친 경우 먼저 거래 내역을 확인한다.

### 로그인, 보안 메일, 연결 관리

- **관리 메뉴 → 로그인 보안**(`/admin/login-security`)에서 현재 시간대와 직전 23시간의 비밀번호 대조 결과, 잠금, IP 제한, 프록시 경로 및 전달 헤더 무시 비율을 확인한다. 계정은 해시 일부로 표시하고 IP는 가린다. 시간당 상세 집계 필드는 2천 개로 제한하며 넘치면 화면에 알린다. 계정별 잠금 기준은 기존 5회다. 별도로 전체 로그인 실패가 5분간 `security.login.alert-failures`회(기본 30회)에 도달하면 활성 관리자에게 메일을 보낸다. 같은 알림은 15분간 한 번만 생성한다. DB 저장 오류 시 Redis에 요약 한 건을 최대 24시간 유지하고 30초마다 다시 시도한다.
- 새 기기, 비밀번호 변경, 관리자 복구 코드·인증 앱 변경에 대한 알림은 계정 변경과 동일한 DB 트랜잭션에 저장한다. 저장에 실패하면 해당 변경도 취소한다. 새 기기 알림을 중복 방지하는 표시는 커밋 후에만 남긴다. 실제 메일 발송은 백그라운드에서 수행한다.
- 이 알림과 로그인 실패 급증 알림은 `security_mail`에 회원 번호·종류와 처리 상태를 기록한다. 발송 시 주소와 관리자 권한을 다시 확인한다. 실패하면 1분, 5분, 15분, 60분 간격으로 최대 4회 재시도한다. 24시간을 넘긴 알림은 보내지 않으며 미발송 종료 건수는 7일간 관리자 화면에서 확인할 수 있다. 전송 직후 서버 장애가 발생하면 같은 안내가 다시 올 수 있다. 인증번호와 복구 코드 원문은 발송 대기열에 넣지 않는다.
- 여러 서버에서는 같은 DB·Redis를 사용하고 모든 서버에서 `STUDY_CHAT_CLUSTER_ENABLED=true`와 동일한 `STUDY_CHAT_CLUSTER_TOPIC`을 설정한다. 환경별로 채널을 분리한다. 커밋 후 해당 기기의 채팅, 옥상, 실시간 알림 연결을 닫는다. [Redis Pub/Sub의 전달 특성](https://redis.io/docs/latest/develop/pubsub/)을 고려해 채팅 연결은 30초마다 DB와 대조하고 옥상은 주기적으로 세션을 확인한다. 알림은 전송 전에도 세션을 확인한다.

### 개인정보와 의존성

- 가입·변경·복구 시 이메일 증명을 확인한 후 [Pwned Passwords 범위 조회](https://haveibeenpwned.com/API/v3#SearchingPwnedPasswordsByRange)로 유출 여부를 확인한다. SHA-1 해시 앞 5자리만 전송하고 응답 패딩을 요청한다. 로그인에는 호출하지 않는다. `security.password.pwned-mode` 기본값은 `best-effort`다. 통신 실패 시 로컬 정책을 유지한다. 조회 실패 때 변경을 거절하려면 `required`, 외부 전송을 끄려면 `off`를 사용한다. 유출된 값을 입력했다면 다른 비밀번호를 정하고 이메일을 다시 인증한다.
- 새 일반 사진과 유료 사진은 S3 저장 또는 암호화 전에 EXIF 위치 정보, 촬영 장비, 설명 등을 제거한다. 회전 방향과 GIF 재생 정보는 보존한다. 기존 저장 파일과 관리자 파일은 변경하지 않는다.
- 장애 기록의 마지막 발생 시각으로부터 `security.incident.ip-retention-days`일(기본 30일)이 지나면 IP와 중복 집계 키를 삭제한다. 기동 1분 후부터 한 시간마다 적용하며 **기존 장애 기록도 대상**이다. 영구 차단 목록이나 로그인 세션은 삭제하지 않는다. 차단 목록·접속 경로와 개별 장애 위치 열람은 관리자 번호와 작업을 기록한다.
- 서버와 앱에 [Dependabot 주간 업데이트](https://docs.github.com/en/code-security/how-tos/secure-your-supply-chain/secure-your-dependencies/configure-version-updates)를 설정했다. CI에서 서버 컨테이너와 Android 릴리스 의존성을 [Trivy](https://trivy.dev/latest/docs/coverage/language/java/)로 검사하고 수정 버전이 있는 HIGH·CRITICAL 취약점이 발견되면 실패한다. iOS·macOS 전용 바이너리는 별도 점검 대상이다. 저장소 설정에서 Dependabot 알림 활성화 여부를 확인한다. 로그인 제한과 이미지 삭제 통합 테스트는 서버 검증 및 정기 복구 워크플로에 포함된다.

## 변경 전 검토 기록

아래는 서버 저장소 `933ff318` 당시의 조사 내용이다. 적용한 정책과 설정은 위의 배포 안내를 기준으로 한다.

서버 코드, 웹 화면, Compose, CI와 기존 테스트를 검토했다. 운영 AWS 설정, 실제 DB 권한, S3 공개 범위, 별도 앱의 기기 내 저장 방식은 확인하지 않았다. 이 문서는 개선 제안이며 침해 사실을 판단한 결과가 아니다.

## 적용 순서

| 시점 | 우선 조치 | 완료 기준 |
|---|---|---|
| 운영 점검 | ALB 경로, 쿠키, DB 실행 계정 확인 | 정상 사용자가 ALB 주소 하나로 집계되지 않고 앱이 전용 계정으로 동작한다. |
| 첫 개발 | 비밀번호 복구·변경과 세션 종료 연결 | 복구 전 기기의 웹·앱 세션과 실시간 연결이 해당 회원에게만 무효화된다. |
| 다음 개발 | 쿠키 인증 요청의 CSRF 보호 통일 | 계좌·회원·관리자 변경 요청에 동일한 보호 원칙을 적용하고 앱 로그인도 유지한다. |
| 병행 진행 | 관리자 추가 인증, MySQL과 S3 연동 전환 준비 | 관리자 복구 수단을 확보하고 DB 복원과 파일 접근을 별도 환경에서 검증한다. |
| 후속 개선 | 비밀번호 정책, 업로드, 개인정보, 의존성 관리 | 아래 항목별 확인 기준을 배포 점검에 추가한다. |

## 1. 운영 환경에서 먼저 확인할 것

### ALB와 공유 IP

이미 [접속 주소 판정](../src/main/java/spring/study/common/component/IpBlockClientAddress.java#L53)과 [ALB 상태 검사](../src/main/java/spring/study/common/component/AlbHealthCheckFilter.java)를 분리했다. [로그인 한도](../src/main/resources/redis/password-attempt.lua#L9)도 계정, IP, 둘의 조합을 구분한다. 다만 같은 IP에서 여러 계정의 실패가 쌓이면 정상 사용자의 새 비밀번호 로그인도 일시 제한될 수 있다.

- EC2 앱 포트의 인바운드는 해당 ALB 전용 보안 그룹으로 제한한다. 모든 가용 영역의 ALB 서브넷을 확인하고 전달 방식은 `Append`, 클라이언트 포트 보존은 끔으로 맞춘다. [AWS 보안 그룹 지침](https://docs.aws.amazon.com/elasticloadbalancing/latest/application/load-balancer-update-security-groups.html)과 [전달 헤더 설정](https://docs.aws.amazon.com/elasticloadbalancing/latest/application/x-forwarded-headers.html)
- 대상 그룹의 `Healthy`는 상태 검사 결과다. [배포 절차](access-protection.md#aws-alb-적용-순서)에 따라 Wi-Fi와 LTE로 각각 `/admin/ip-blocks`를 새로 열어 **신뢰 프록시 경유**, **서버 연결 상대**, **판정에 쓰는 IP**를 비교한다. 두 네트워크의 IP가 반드시 달라야 하는 것은 아니다. 모든 정상 경로를 확인한 뒤에만 프록시 전용 모드를 검토한다.
- 운영 HTTPS에서 [인증 쿠키](../src/main/java/spring/study/jwt/service/JwtCookieService.java#L81)의 `Secure`, `HttpOnly`, `SameSite` 적용 여부를 확인한다. 쿠키 값은 기록하지 않는다. [OWASP 세션 관리](https://cheatsheetseries.owasp.org/cheatsheets/Session_Management_Cheat_Sheet.html)
- 로그인 제한 사유별 건수와 전달 헤더 무시 비율을 집계한다. IP 단위 제한이 급증하면 경로 설정과 계정별 실패 분포를 먼저 본다. 새 기기에서 민감한 작업이 이어지는 경우 추가 인증을 사용한다. IP 변경만으로 영구 차단하거나 로그아웃시키지 않는다. [OWASP 로그인 보호 지침](https://cheatsheetseries.owasp.org/cheatsheets/Credential_Stuffing_Prevention_Cheat_Sheet.html#ip-mitigation-and-intelligence)

### DB 계정과 버전

[기본 Compose](../docker-compose.yml#L103)는 앱에 MySQL `root` 계정을 지정하며 [운영용 추가 설정](../docker-compose.production.yml)에는 계정 재정의가 없다. 운영 배포에서 별도로 바꿨는지 확인한다. 관리자 계정을 앱과 공유하면 앱의 권한 범위가 서비스 데이터 처리에 필요한 수준을 넘어선다.

1. 실제 앱 연결 계정과 부여된 권한을 확인한다. 앱의 데이터 조회·변경 권한, Flyway의 스키마 변경 권한, 백업 권한을 분리한다. 기존 관리자 계정은 앱 전환을 검증한 뒤 앱 설정에서 제거한다. [OWASP DB 최소 권한](https://cheatsheetseries.owasp.org/cheatsheets/Database_Security_Cheat_Sheet.html#least-privilege)
2. [기본 이미지](../docker-compose.yml#L3)는 MySQL 8.0.33이다. [MySQL 8.0 지원 종료 공지](https://dev.mysql.com/doc/relnotes/mysql/8.0/en/)에 따르면 8.0 계열은 2026년 4월에 수명이 끝났다. 운영 버전도 8.0이면 지원되는 8.4 LTS로 전환을 준비한다. [기존 마이그레이션 CI](../.github/workflows/migrations.yml#L24)가 이미 8.4를 사용한다.
3. **계정 교체와 버전 업그레이드를 따로 배포한다.** 백업을 격리 환경에서 복원해 로그인, 유료 글 구매, 중복 결제 방지, 원장 대조와 스케줄러를 검증한다. 원본 볼륨을 보존하고 이전 버전 복구 절차도 확인한다. [프로젝트 DB 이력 관리](schema-migrations.md)

## 2. 첫 개발 작업 두 가지

### 1순위 · 비밀번호 복구 후 계정 접근 회수

[비밀번호 복구와 변경](../src/main/java/spring/study/member/facade/MemberApiFacade.java#L229)은 이메일 인증을 확인한다. 로그인 중 변경은 현재 브라우저를 로그아웃한다. [비밀번호 저장](../src/main/java/spring/study/member/service/UserService.java#L54) 후 [회원 캐시 갱신](../src/main/java/spring/study/member/component/MemberCacheEventListener.java#L16)은 수행하지만, 두 흐름에서 그 회원의 기존 기기 세션을 모두 폐기하는 처리는 확인되지 않았다.

- 복구가 끝나면 해당 회원의 기존 세션과 남아 있는 복구 인증을 폐기하고 변경 사실을 알린다. 로그인 중 비밀번호 변경도 같은 정책을 권장한다. 일반 로그인과 단순 프로필 수정에는 적용하지 않는다. [OWASP 계정 복구 지침](https://cheatsheetseries.owasp.org/cheatsheets/Forgot_Password_Cheat_Sheet.html)
- 비밀번호 저장과 세션 폐기는 한 트랜잭션으로 처리한다. [기기별 로그아웃](../src/main/java/spring/study/jwt/facade/DeviceSessionApiFacade.java#L33)의 종료 이벤트를 활용해 커밋 후 채팅과 옥상 연결을 정리한다. [세션 ID가 없는 기존 토큰](../src/main/java/spring/study/jwt/component/JwtAuthenticationFilter.java#L70)과 갱신 중인 요청도 같은 기준을 적용받도록 전환 계획을 세운다.
- **완료 기준** — 테스트 계정 하나를 웹과 앱에서 동시에 사용하다 비밀번호를 복구하면 두 기기에서 기존 인증과 갱신이 거절된다. 실시간 연결도 종료된다. 저장 실패 시 기존 세션은 유지되며 같은 IP의 다른 회원에게는 영향이 없다.

### 2순위 · 웹에서 계좌·회원·관리자 변경 요청 보호

브라우저가 로그인 쿠키를 자동으로 보내는 요청에는 사용자가 해당 화면에서 작업을 요청했다는 확인이 필요하다. [유료 게시글·후원·정산](../src/main/java/spring/study/board/config/BoardPaymentSecurity.java#L21)과 [관리자 차단 화면](../src/main/java/spring/study/admin/config/IpBlockSecurityConfig.java#L21)은 별도 CSRF 검사를 적용한다. [기본 보안 설정](../src/main/java/spring/study/member/config/SecurityConfig.java#L43)은 이 검사를 끈다. [일반 계좌](../src/main/java/spring/study/account/controller/AccountApiController.java#L21)와 회원 변경 기능에도 일관된 기준이 필요하다. 기존 로그인 및 계좌 소유자 검증은 계속 유지한다.

- 웹 공통 요청 코드에 토큰 발급·전송·갱신 처리를 준비하고 계좌 이체·해지, 회원 정보 변경, 관리자 변경 작업 순으로 적용한다. [웹 로그아웃](../src/main/java/spring/study/member/controller/MemberApiController.java#L38)도 웹 호출부와 함께 POST로 전환한다. [Spring Security CSRF 처리](https://docs.spring.io/spring-security/reference/servlet/exploits/csrf.html)와 [OWASP 요청 위조 방지](https://cheatsheetseries.owasp.org/cheatsheets/Cross-Site_Request_Forgery_Prevention_Cheat_Sheet.html)
- [웹과 모바일 인증](../src/main/java/spring/study/jwt/component/JwtAuthenticationFilter.java#L70)을 구분한다. 서버에서 Bearer 인증만 허용하고 쿠키로 대체 인증하지 않는 요청에 한해 예외를 검토한다. 클라이언트가 자체 선언한 앱 종류만으로 예외를 주지 않는다.
- **완료 기준** — 테스트 환경에서 웹의 정상 요청은 성공하고 CSRF 토큰이 없거나 일치하지 않는 변경 요청은 데이터 변경 없이 거절된다. 앱의 정상 요청과 소셜 로그인은 유지된다. 결제 재시도 시 기존 중복 처리 방지도 유지된다.

## 3. 다음 보완 항목

| 항목 | 확인한 내용 | 권장 조치와 확인 기준 |
|---|---|---|
| 관리자 추가 인증 | [관리자 역할 검사](../src/main/java/spring/study/admin/controller/AdminApiController.java#L206)와 [관리 작업 기록](../src/main/java/spring/study/studio/ops/OpsControls.java#L75)이 있다. 서버 코드에서 관리자 전용 추가 인증을 확인하지 못했다. | 관리자부터 패스키 또는 인증 앱과 복구 수단을 등록한다. 웹·앱·소셜 로그인 뒤에도 관리자 권한 사용 시 적용한다. 회원 강제 탈퇴, 차단, 관리자 파일 열람 시 최근 인증을 확인하고 결과를 기록한다. 관리자 계정이 하나라면 복구를 먼저 연습한다. [OWASP 다중 인증](https://cheatsheetseries.owasp.org/cheatsheets/Multifactor_Authentication_Cheat_Sheet.html) |
| S3 접근 권한 | [S3 설정](../src/main/java/spring/study/aws/config/S3Config.java#L19)은 설정값에서 정적 키를 읽어 AWS SDK for Java 1.x 클라이언트를 만든다. [1.x 지원](https://aws.amazon.com/blogs/developer/announcing-end-of-support-for-aws-sdk-for-java-v1-x-on-december-31-2025/)은 2025년 12월에 종료됐다. | SDK 2.x와 [EC2 IAM 역할의 임시 자격 증명](https://docs.aws.amazon.com/IAM/latest/UserGuide/best-practices.html)으로 전환한다. 일반 이미지와 관리자 버킷 권한을 구분하고, 정적 키 없이도 유료 이미지 열람과 관리자 파일 버전 복구가 되는지 확인한 뒤 기존 키를 폐기한다. |
| 비밀번호 정책 | [가입](../src/main/java/spring/study/member/facade/MemberApiFacade.java#L73)·변경·복구에서 빈 값과 이메일 인증을 확인한다. 새 비밀번호의 길이·흔한 비밀번호를 일관되게 검사하는 서버 정책을 확인하지 못했다. | 세 흐름에서 같은 검사를 사용한다. 비밀번호 단독 로그인은 [NIST 지침](https://pages.nist.gov/800-63-4/sp800-63b.html)을 참고해 최소 15자와 흔하거나 유출된 값 차단을 권장한다. [BCrypt 입력 길이](https://cheatsheetseries.owasp.org/cheatsheets/Password_Storage_Cheat_Sheet.html#bcrypt)를 고려해 한글과 긴 문장의 바이트 경계를 시험하고 기존 회원의 로그인을 유지한다. |
| 이미지 업로드 | [공통 이미지 검사](../src/main/java/spring/study/common/component/ImageFiles.java#L24)는 확장자 검사와 실제 포맷 검사를 분리한다. [채팅](../src/main/java/spring/study/chat/facade/ChatApiFacade.java#L225), [일기](../src/main/java/spring/study/diary/facade/DiaryApiFacade.java#L39), [프로필](../src/main/java/spring/study/member/facade/MemberApiFacade.java#L116)에서 공통으로 강한 검사를 적용하지 않는다. | 저장 전에 실제 형식, 이미지 크기, 총 픽셀 수와 애니메이션 프레임 수를 제한한다. 위치 메타데이터 제거를 검토하고 정상 사진의 방향과 GIF 동작은 보존한다. 거절된 파일은 S3와 DB에 남지 않아야 한다. [OWASP 업로드 지침](https://cheatsheetseries.owasp.org/cheatsheets/File_Upload_Cheat_Sheet.html) |
| IP·이메일 노출 최소화 | [활성 로그인 목록](../src/main/java/spring/study/admin/facade/AdminApiFacade.java#L105)은 세션 저장 IP로 위치를 조회한다. [위치 서비스](../src/main/java/spring/study/common/service/IpLocationService.java#L100)는 캐시에 없는 공인 IP를 설정된 외부 서비스에 보낼 수 있다. | 목록에는 이메일·IP 일부만 표시하고 IP의 기록 시점을 명시한다. 위치는 필요할 때 개별 조회하거나 로컬 자료로 처리한다. 원문 접근 권한과 보존 기간을 정하고 열람 기록에는 원문을 반복 저장하지 않는다. [OWASP 로그 지침](https://cheatsheetseries.owasp.org/cheatsheets/Logging_Cheat_Sheet.html) |

## 4. 운영 부담을 줄이는 후속 작업

- **세션 갱신** — 현재 [갱신 로직](../src/main/java/spring/study/jwt/component/SessionRenewal.java#L28)은 [만료까지 하루 이하](../src/main/java/spring/study/jwt/component/JwtTokenProvider.java#L165)일 때 리프레시 토큰을 교체한다. 모바일부터 갱신마다 교체하고 재사용을 감지하는 방안을 검토한다. 정상 병렬 요청과 응답 유실을 구분할 수 있는지 먼저 시험한다. [RFC 9700의 갱신 토큰 보호 원칙](https://www.rfc-editor.org/rfc/rfc9700.html#section-4.14.2)을 참고한다.
- **결제 확인** — 현재 [내부 모의 잔액](../README.md#작성자-후원과-채팅방-더치페이)과 [거래 잠금 및 중복 방지](../src/main/java/spring/study/account/facade/AccountApiFacade.java#L84)를 유지한다. 정산 계좌 변경이나 새 기기에서 큰 금액을 보낼 때 수취인·금액을 다시 확인한다. 확인 후 거래 정보가 바뀌면 다시 승인받는다. [OWASP 거래 승인 지침](https://cheatsheetseries.owasp.org/cheatsheets/Transaction_Authorization_Cheat_Sheet.html)
- **업데이트 관리** — [기존 CI의 비밀정보 검사](../.github/workflows/verify.yml#L19)를 유지한다. 저장소에서 [Dependabot 알림](https://docs.github.com/en/code-security/concepts/supply-chain-security/dependabot-alerts)이 켜져 있는지 확인하고 Gradle 의존성 및 컨테이너 기본 이미지의 지원 종료 일정을 함께 관리한다. 중요 알림에는 담당자와 조치 기한을 지정한다.

첫 변경의 회귀 검증은 기존 `MemberPasswordChangeControllerTest`, `JwtAuthenticationLifecycleTest`를 활용하고, 다음 변경은 `BoardPaymentSecurityTest`와 `IpBlockSecurityTest`의 권한·CSRF 검증 방식을 재사용한다. 이 문서의 완료 기준은 향후 구현을 검증할 항목이다.
