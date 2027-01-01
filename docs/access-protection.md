# 접속 경로 확인과 로그인 보호

**같은 공인 IP를 쓴다는 사실만으로 동일인이나 우회 접속을 확정할 수 없다.** 가족의 기기, 통신사 공유 주소, 실제로 그 네트워크를 거친 요청은 서버에서 같은 주소로 보일 수 있다. 서비스가 기록하는 것은 서버가 확인한 접속 경로, 인증 상태, 요청 패턴이다. [OWASP의 세션 식별 한계](https://cheatsheetseries.owasp.org/cheatsheets/Session_Management_Cheat_Sheet.html#binding-the-session-id-to-other-user-properties)

## 1. 관리자가 먼저 확인할 항목

`/admin/ip-blocks`의 **현재 접속 경로**에서 관리자의 요청을 서버에 전달한 연결 상대와 실제 판정 IP를 비교한다. 프록시를 쓰는데 전달 헤더가 무시되면 운영 프록시의 주소와 설정을 먼저 맞춘다. `/admin/system/incidents`의 4xx 내역에서는 같은 시각의 요청 경로, 상태 코드, **접속 경로와 처리 결과**를 확인한다. 아래 표의 경로 정보는 새 버전이 기록한 요청부터 표시된다.

**활성 로그인**에는 로그인하거나 리프레시 토큰을 교체할 때 저장한 IP의 일부가 표시된다. Wi-Fi에서 LTE로 바꾸고 목록만 새로고침하면 예전 IP가 남을 수 있다. 웹 관리자 → **IP·이메일 영구 차단**을 새로 열어 현재 요청을 확인한다. 화면 상단에 **현재 접속 경로**가 없으면 관리자 대시보드 → **서버 상태**의 실행 버전과 실제 배포 이미지를 대조한다. 이 화면은 `1372bc83`에서 추가됐다.

| 표시 | 확인한 사실과 조치 |
|---|---|
| 직접 연결 | 서버가 본 연결 상대 주소를 사용했다. 앞에 프록시가 있다면 연결 상대가 프록시 주소인지 먼저 확인한다. |
| 직접 연결 · 전달 헤더 무시 | 신뢰 목록에 없는 상대가 주소 헤더를 보냈다. 설정되지 않은 정상 프록시도 이 결과가 나온다. 헤더에 적힌 주소는 차단 근거로 사용하지 않는다. |
| 신뢰 프록시 경유 | 등록한 프록시를 통해 주소를 확인했다. 본인 여부는 별도로 판단한다. |
| 프록시 전달 주소 확인 실패 | 설정한 헤더가 없거나 신뢰 경계를 확인할 수 없어 요청을 거절했다. 이때 표시되는 주소는 연결 상대다. |
| 프록시 외 직접 연결 거부 | 프록시 전용 모드에서 등록되지 않은 상대가 원본 서버로 접속했다. 상태 확인 요청의 경로와 출처도 확인한다. |
| 회원 세션·관리자 세션 | 서버가 인증 토큰과 계정 상태를 확인했다. 세션 ID가 있으면 유효한 로그인 기기인지도 확인한다. |
| 인증 미확인 | 일반 방문자, 토큰 만료, 로그인 전 요청, 인증 필터에 도달하기 전에 거절된 요청이 포함된다. |
| 일시 제한 | 비밀번호 실패, 요청량, 미등록 경로 중 실제 적용된 한도를 표시한다. 여러 한도에 걸리면 가장 오래 기다려야 하는 한도를 표시한다. |

집 주소로 보이는 기록이 있다면 같은 시각의 프록시 접근 기록과 서버 기록을 대조한다. 프록시가 관측한 실제 상대 주소와 앱에서 채택한 주소가 다르면 헤더 처리 순서와 신뢰 목록부터 확인한다. 둘 다 같은 집 공인 주소여도 실제 기기와 접속자는 특정할 수 없다. 회원은 `/member/devices`에서 모르는 로그인 세션을 종료할 수 있다. 이 목록에는 로그인 전 실패 이력이 포함되지 않는다.

## 2. 프록시 배포

운영 Compose 파일은 아래 환경 변수를 앱으로 전달한다. Spring 설정에 대응하는 값이 명시돼 있으면 그 값을 우선한다. 실제 프록시 주소와 헤더를 확인하기 전에는 집 IP나 사설망 전체를 신뢰 목록에 넣지 않는다.

| 환경 변수 | Spring 설정 | 기본값 |
|---|---|---|
| `STUDY_ALB_HEALTH_SOURCES` | `security.ip-block.alb-health-sources` | 빈 목록. ALB 상태 검사만 허용할 연결 상대 IP 또는 CIDR을 쉼표로 구분 |
| `STUDY_TRUSTED_PROXIES` | `security.ip-block.trusted-proxies` | 빈 목록. 실제로 관리하는 프록시 IP 또는 좁은 CIDR을 쉼표로 구분 |
| `STUDY_CLIENT_IP_HEADER` | `security.ip-block.client-header` | `X-Forwarded-For`. 단일 주소만 전달하는 환경에서는 `X-Real-IP` 또는 `CF-Connecting-IP`를 명시 |
| `STUDY_PROXY_ONLY` | `security.ip-block.proxy-only` | `false`. `true`일 때 신뢰 목록이 비어 있으면 시작을 중단 |

1. **접속 경계를 확인한다.** 원본 서버에 직접 들어올 수 있는 경로를 방화벽이나 보안 그룹에서 실제 프록시로 한정한다. 프록시가 외부에서 받은 주소 헤더를 정리하고 연결 상대를 정확히 전달하는지 확인한다. 앱이 주소를 계산하므로 Tomcat이 먼저 연결 주소를 덮어쓰지 않게 한다. 운영 Compose의 `SERVER_FORWARD_HEADERS_STRATEGY`는 `none`이다. HTTPS를 프록시에서 종료한다면 로그인 리디렉션 주소와 쿠키 설정도 확인한다. [MDN의 전달 주소 신뢰 기준](https://developer.mozilla.org/en-US/docs/Web/HTTP/Reference/Headers/X-Forwarded-For#security_and_privacy_concerns)
2. **프록시 구성에 맞는 헤더를 고른다.** Nginx가 유일한 진입점이면 실제 원격 주소로 `X-Forwarded-For`를 덮어쓰는 구성이 단순하다. 여러 프록시가 주소를 덧붙인다면 앱에 가까운 쪽부터 신뢰하는 프록시 주소만 건너뛰고 처음 만난 외부 주소를 채택한다. 이 주소보다 왼쪽의 주장은 무시한다. 주소에 포트가 붙지 않도록 구성한다. [Nginx 주소 처리](https://nginx.org/en/docs/http/ngx_http_realip_module.html#real_ip_recursive)와 [프록시 전달 방식](https://nginx.org/en/docs/http/ngx_http_proxy_module.html#var_proxy_add_x_forwarded_for)
3. **Cloudflare를 쓴다면 원본 연결을 먼저 인증한다.** 해당 사이트를 통해서만 들어온다는 보장이 있을 때 `CF-Connecting-IP`를 선택한다. 중간에 Nginx가 있다면 그 계층에서 출처를 검증하고 하나의 정리된 헤더만 전달한다. Workers 사용 여부도 확인한다. [Cloudflare 공식 헤더 안내](https://developers.cloudflare.com/fundamentals/reference/http-headers/#cf-connecting-ip)
4. **허용 범위를 검증하고 전용 모드를 켠다.** 신뢰하는 프록시의 일반 요청에서 전달 주소가 누락되거나 잘못되면 `400`을 반환한다. ALB 자체 상태 검사는 아래 전용 경로로 분리한다. 웹·앱 요청과 상태 검사를 확인한 뒤 `STUDY_PROXY_ONLY=true`를 적용하면 프록시를 거치지 않은 일반 요청에 `403`을 반환한다.

### AWS ALB 적용 순서

클라이언트 → AWS Application Load Balancer(ALB) → EC2의 앱 포트로 연결되고 현재 신뢰 목록이 비어 있는 경우에 적용한다. ALB도 프록시다. 목록을 비우면 앱은 전달 헤더를 무시하고 ALB 노드의 사설 주소를 접속자 IP로 사용할 수 있다. 그러면 여러 사용자의 로그인 실패와 비회원 요청이 같은 주소에 합산된다.

1. **ALB와 연결 경로를 확인한다.** EC2 → 로드 밸런서 → 해당 ALB → **네트워크 매핑**에서 활성화된 모든 가용 영역의 서브넷 ID를 확인한다. VPC → 서브넷에서 각 ID에 해당하는 CIDR을 찾는다. [ALB 서브넷](https://docs.aws.amazon.com/elasticloadbalancing/latest/application/load-balancer-subnets.html)이 바뀌면 두 목록도 갱신한다. 한 번 관측한 IP 하나, 서버 공인 IP, VPC 전체 대역을 넣지 않는다.
2. **대상 포트를 보호한다.** EC2에 연결된 모든 보안 그룹에서 앱 포트(기본 `8080`)와 상태 검사 포트의 인바운드 출처를 [해당 ALB 전용 보안 그룹](https://docs.aws.amazon.com/elasticloadbalancing/latest/application/load-balancer-update-security-groups.html)으로 제한한다. ALB의 [X-Forwarded-For 처리 방식](https://docs.aws.amazon.com/elasticloadbalancing/latest/application/x-forwarded-headers.html)은 `Append`, 클라이언트 포트 보존은 끔으로 설정한다. 기존 대상 그룹 상태 검사 설정은 복구를 위해 기록해 둔다.
3. **상태 검사만 먼저 배포한다.** 아래 예시의 두 CIDR을 실제 ALB 서브넷 목록으로 교체한 뒤 서버의 외부 `application.properties`에 적용한다. 이 경로가 포함된 새 앱 이미지를 모든 대상에 배포한다. 일반 접속의 신뢰 목록은 이 단계에서 비워 둔다.

   ```properties
   server.forward-headers-strategy=none
   security.ip-block.alb-health-sources=192.0.2.0/27,198.51.100.0/27
   security.ip-block.trusted-proxies=
   security.ip-block.client-header=X-Forwarded-For
   security.ip-block.proxy-only=false
   ```

4. **상태 검사 경로를 전환한다.** EC2 → 대상 그룹 → 해당 그룹 → **상태 검사**에서 HTTP(S) 경로를 `/internal/health/alb`, 포트를 트래픽 포트, 성공 코드를 `200`으로 설정한다. 모든 대상이 **Healthy**인지 확인하고 다음 단계로 넘어간다. [AWS 대상 그룹 상태 검사](https://docs.aws.amazon.com/elasticloadbalancing/latest/application/target-group-health-checks.html)
5. **전달 IP를 활성화한다.** 웹의 `/admin/ip-blocks`에서 **서버 연결 상대**가 실제 ALB 노드인지 확인한다. [EC2 네트워크 인터페이스의 설명](https://docs.aws.amazon.com/AWSEC2/latest/UserGuide/requester-managed-eni.html)으로 대조할 수 있다. 공유 게이트웨이로 보인다면 신뢰 범위를 늘리지 말고 연결 경로를 먼저 확인한다. ALB만 앱에 접근할 수 있음을 확인한 후 위 설정의 한 줄을 `security.ip-block.trusted-proxies=${security.ip-block.alb-health-sources}`로 교체하고 앱을 재시작한다.
6. **LTE와 Wi-Fi에서 검증한다.** `/admin/ip-blocks`에 **신뢰 프록시 경유**가 표시되고 **서버 연결 상대**에는 ALB 사설 IP, **판정에 쓰는 IP**에는 ALB가 관측한 클라이언트 IP가 나와야 한다. 필요하면 새로 로그인해 활성 로그인 목록도 확인한다. 모든 대상이 계속 Healthy이고 일반 요청이 모두 ALB 경유임을 확인한 뒤에만 `security.ip-block.proxy-only=true`를 선택한다.

환경 변수로 운영한다면 3단계에서 `STUDY_ALB_HEALTH_SOURCES`만 채우고, 5단계에서 `STUDY_TRUSTED_PROXIES`에 같은 CIDR 목록을 설정한다. 위 예시처럼 속성 파일에 고정값을 함께 넣지 않는다. Compose 환경 변수를 바꿨다면 앱 컨테이너를 다시 생성한다.

**상태 코드** — 쿼리 없는 `GET /internal/health/alb`에서 연결 상대가 상태 검사 목록에 있고 [ALB 상태 검사 형식](https://docs.aws.amazon.com/elasticloadbalancing/latest/application/load-balancer-troubleshooting.html)(`User-Agent: ELB-HealthChecker/2.0`, 클라이언트 전달 헤더 없음)과 일치해야 한다. 앱의 [Spring Boot 준비 상태](https://docs.spring.io/spring-boot/4.0/reference/features/spring-application.html#features.spring-application.application-availability.readiness)가 트래픽을 받을 수 있으면 `200`, 준비 중이면 `503`을 본문 없이 반환한다. DB와 Redis를 별도로 조회하지 않는다. 브라우저에서 직접 열거나 목록이 비어 있으면 `404`가 정상이다. 상태 검사 목록만으로는 일반 요청의 전달 IP를 신뢰하지 않는다.

**복구** — 4단계에서 상태 검사가 실패하면 기존 상태 검사 경로와 성공 코드를 복원하고 연결 상대와 포트를 확인한다. 5단계 이후 일반 접속에 문제가 생기면 보안 그룹과 전용 상태 검사는 유지하고 `security.ip-block.proxy-only=false`, `security.ip-block.trusted-proxies=`로 되돌린 뒤 앱을 재시작한다. 이전 이미지로 복구할 때는 기존 경로가 정상 응답하는지 확인하고 대상 그룹의 설정을 먼저 복원한다.

## 3. 공격 제한과 정상 접속 보호

[비밀번호 로그인](../src/main/java/spring/study/member/component/PasswordLoginGuard.java)은 웹과 앱에서 같은 [Redis 한도](../src/main/resources/redis/password-attempt.lua)를 사용한다. 다음 수치는 이 프로젝트의 초기 운영값이다. 계정 단위 제한과 일시적인 출처별 제한을 함께 사용한다. [OWASP 로그인 제한 지침](https://cheatsheetseries.owasp.org/cheatsheets/Authentication_Cheat_Sheet.html#login-throttling)과 [IP 기반 대응 지침](https://cheatsheetseries.owasp.org/cheatsheets/Credential_Stuffing_Prevention_Cheat_Sheet.html#ip-mitigation-and-intelligence)

| 최근 구간에서 허용하는 횟수 | 제한을 받는 다음 요청 |
|---|---|
| 웹·앱과 모든 IP를 합쳐 같은 계정에서 연속 실패 5회 / 15분 | 다섯 번째 실패 즉시 해당 계정의 비밀번호 로그인을 15분간 제한 |
| 여러 계정을 합쳐 같은 IP에서 실패 20회 / 5분 | 해당 IP의 비밀번호 로그인 |
| 성공 포함 IP당 30회 / 1분 | 해당 IP의 비밀번호 확인 |
| 비회원의 미등록 경로 요청 IP당 20회 / 1분 | 같은 IP에서 미등록 경로를 요청할 때만 추가 적용 |

비밀번호를 대조하기 전에 Redis에 확인 중인 요청을 등록한다. 확인 중인 요청과 실패 횟수를 합쳐 5회를 넘지 않도록 하며, 실제 실패한 요청만 계정 잠금에 반영한다. 비밀번호가 맞으면 해당 계정의 실패 횟수만 초기화한다. 내부 오류는 실패 횟수에 포함하지 않는다. 비밀번호 변경·복구가 DB에 커밋되면 계정 잠금도 해제된다. IP별 한도와 다른 회원의 기록은 유지한다.

계정이 없어도 같은 검증 비용과 실패 응답을 적용한다. 처음 4회에는 남은 시도 횟수를 안내하고, 다섯 번째에는 즉시 HTTP 429와 `Retry-After` 헤더로 남은 초를 알린다. 이후 거절된 요청은 잠금을 연장하지 않는다. 제한 저장소 장애 시 503을 반환한다.

비밀번호 제한으로 기존 세션, 채팅, 알림이나 다른 API를 끊지 않는다. 같은 IP를 쓰는 다른 계정에는 계정 잠금이 적용되지 않는다. 다만 IP 전체의 단기 한도까지 도달하면 정상 이용자의 **새 비밀번호 로그인**도 잠시 기다릴 수 있다. 소셜 로그인, 계정 복구 및 서비스 전체 요청량 제한은 별도로 유지한다. 직접 연결·프록시 경유 여부, 브라우저 이름, 기기 표시값은 로그인 권한을 부여하지 않는다.

## 4. 기존 기록과 전환

- `blocked_ip`에서 관리자 ID가 없고 규칙이 `REPEATED_4XX` 또는 `LOGIN_FAILURES`인 행은 이력으로만 취급한다. `/admin/ip-blocks`에서 최근 30건을 확인할 수 있다. 관리자가 수동으로 등록한 주소와 출처가 불명확한 기존 차단은 계속 적용한다.
- 관리자 차단이 필요한 기존 자동 차단 주소는 같은 화면에서 명시적으로 등록할 수 있다. 이메일 인증 차단 정책은 그대로 유지한다.
- 새 버전은 `login_ip_attempt`와 `client_error_ip_attempt`를 읽거나 쓰지 않는다. [Flyway V20270101_01](schema-migrations.md#종료된-기능의-테이블-정리)은 두 테이블이 구조·의존성 검사를 통과하면 기존 기록과 함께 삭제한다. 적용 전에 이전 차단 규칙을 쓰는 구버전 인스턴스를 모두 중지한다. `blocked_ip`는 유지한다.
