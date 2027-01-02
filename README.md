# Study Backend Project

사진과 동영상이 담긴 게시글을 공유하고, 채팅방에서 모임을 정한 뒤, 프로젝트와 할 일을 함께 관리하는 커뮤니티 서비스입니다. Spring Boot 4.0.10과 Java 17을 사용하며, 이 저장소에 Thymeleaf 웹 화면과 모바일 앱용 API가 함께 있습니다.

[운영 서비스](https://www.kwanwoo.site) · [Redis와 Kafka의 역할](#redis와-kafka의-역할) · [로컬 실행](#실행-방법) · [테스트](#테스트) · [모바일 OpenAPI](docs/mobile.openapi.json) · [배포 전 확인](#배포-전-확인)

## 프로젝트 핵심

| 하고 싶은 일 | 시작 위치 | 제공 기능 |
| --- | --- | --- |
| 글과 사람 찾기 | [게시글 홈](#피드와-통합-검색) · `/board/main` | 최신 글, 인기·개인 추천, 팔로우 추천, 통합 검색, 내 활동 |
| 개인 기록 관리 | [내 기록과 할 일](#내-기록과-할-일) · `/todo` | 메모 자동 저장, 비공개 사진 일기, 반복 일정, 집중 타이머, 주간·월간 회고 |
| 함께 작업하기 | [내 작업실](#내-작업실과-협업) · `/studio` | 개인·채팅방 프로젝트, 칸반, 모임과 회의록, 챌린지, 템플릿 복제 |
| 대화와 통화 이어가기 | [채팅](#여러-기기의-채팅과-통화) · `/chat/chatList` | 여러 기기 동기화, 파일 전송, 음성·영상 통화, 화면 공유, 웹 알림과 앱 푸시 |
| 콘텐츠 구매와 정산 | [모의 계좌](#계좌) · `/account` | 입출금·예적금, 유료 게시글, 후원, 더치페이, 템플릿 구매·환불 |
| 서비스 운영 | [관리자 대시보드](#운영-및-장애-대응) · `/admin/administrator` | 신고·상소, 로그인 보안, 장애 이력, Kafka 재처리, Redis 지표 |

## 목차

- [프로젝트 핵심](#프로젝트-핵심) · [주요 기능](#주요-기능) · [계좌](#계좌) · [거래 승인](#거래-승인) · [템플릿 스토어](#템플릿-스토어) · [옥상 놀이터](#옥상-놀이터)
- [시스템 아키텍처](#시스템-아키텍처) · [Redis와 Kafka의 역할](#redis와-kafka의-역할) · [채팅 및 알림 처리 흐름](#채팅-및-알림-처리-흐름) · [활동 분석과 검색](#활동-분석과-검색) · [음성 통화 흐름](#음성-통화-흐름)
- [웹과 모바일 인증](#웹과-모바일-인증) · [관리자 인증과 복구](#관리자-인증과-복구) · [접속 경로와 로그인 보호](#접속-경로와-로그인-보호) · [주요 경로](#주요-경로)
- [기술 스택](#기술-스택) · [실행 방법](#실행-방법) · [개발 전 검사](#개발-전-검사) · [테스트](#테스트)
- [배포 전 확인](#배포-전-확인) · [TURN 배포 설정](#turn-배포-설정) · [운영 및 장애 대응](#운영-및-장애-대응)

## 주요 기능

### 피드와 통합 검색

- `/board/main`에서 최신 게시글 옆의 탭을 선택합니다. 모바일 웹에서는 검색창 옆 **모아보기**로 같은 탭을 엽니다. **이어서 하기**에서 주요 일정과 최근 활동을 확인하고, **내 활동**에서 이번 주·이번 달 활동 횟수와 활동 달력을 봅니다.
- **인기·추천**에서 최근 1시간·오늘·최근 7일의 인기 글을 비교합니다. **내 추천**은 관심 있는 작성자의 글과 주간 인기 글에서 이미 활동한 글과 본인 글을 제외합니다. **팔로우 추천**은 공통으로 팔로우하는 공개 계정을 참고합니다.
- `/search`에서 게시글, 회원, 저장한 글, 대화, 할 일, 메모, 일기, 영상을 검색합니다. 게시글은 본문·작성자·댓글·답글별로 더 볼 수 있습니다. 두 글자부터 공개 무료 게시글에 있는 단어를 최대 8개 제안합니다.
- **최근 검색 · 본 게시글**은 기본적으로 꺼져 있습니다. 켜면 공개 무료 글에서 확인한 검색어 최대 10개와 최근 본 공개 무료 글 최대 30개를 저장합니다. **전체 삭제**는 기록만 지우고, 저장을 끄면 두 목록과 설정을 함께 지웁니다.
- **오늘 인기 검색어**는 개인 기록 저장 여부와 별도로 집계합니다. 세 명 이상이 검색한 공개 글의 단어를 최대 10개 표시합니다. 개인 메모·일기·대화·회원 검색과 입력 중인 자동완성은 집계에서 제외합니다. [집계 범위와 보관 정책](docs/redis-features.md#개인-기록과-추천)

### 내 작업실과 협업

`/studio`에서 개인 일정과 채팅방 활동을 관리합니다. 기존 `/organizer` 링크도 해당 작업실 탭으로 연결됩니다.

| 메뉴 | 사용 방법 |
| --- | --- |
| 오늘·일정 | 오늘 할 일과 집중 시간을 확인하고 월간 달력에서 주간 일정과 회고를 엽니다. |
| 프로젝트 | 개인 또는 참여 중인 채팅방에 프로젝트를 만듭니다. 기존 할 일을 연결하거나 새 카드를 만들고 예정·진행 중·완료로 옮기면 원래 할 일에도 반영됩니다. |
| 모임 | 채팅방에서 약속을 확정하고 참석 여부, 회의록, 담당 할 일, 공지와 예약 발송을 관리합니다. 참석자를 바탕으로 더치페이를 요청할 수 있습니다. |
| 보관함 | 폴더별 저장한 글, 소장본, 저장한 메시지, 내 게시글, 공유 메모와 메모 휴지통을 관리합니다. |
| 챌린지·프로필 | 개인·초대·채팅방 챌린지에서 인증하고 활동을 돌아봅니다. 프로필에 표시할 목표, 대표 글, 프로젝트, 공유 템플릿과 챌린지를 선택합니다. |

회의록에서 문장을 선택해 담당자와 마감일을 지정하면 회의록에 연결된 할 일이 만들어집니다. [모임과 회의록 사용법](docs/member-studio.md#웹-개인-홈과-모임)

채팅방 프로젝트는 현재 참여자만 열 수 있습니다. 참여자가 함께 편집할 때는 열려 있는 탭을 표시하고 저장 시 버전을 확인합니다. 방을 나가면 작성자도 해당 프로젝트에 접근할 수 없습니다.

메모와 사진 게시글에서 **＋ 블록** 또는 새 줄의 `/`로 제목·체크리스트·표·인용문 등을 넣습니다. 메모의 일부나 전체를 템플릿으로 저장한 뒤 시작일을 정해 프로젝트로 복제할 수 있습니다. 예를 들어 `- [ ] 모임 준비 @+3`은 시작일 3일 뒤가 마감인 할 일이 됩니다. [블록·템플릿과 협업 안내](docs/member-studio.md)

### 회원 및 인증

- 회원가입, 로그인, 로그아웃, 회원 검색과 프로필
- 회원 검색은 255자 이내의 이름으로 한 번에 최대 20명을 조회합니다. 응답 항목은 회원 ID, 이름, 프로필 사진으로 제한합니다. 웹은 회원 ID로 프로필을 열고 **회원 더 보기**로 다음 결과를 불러옵니다. [검색 API와 페이지 이동](docs/repository-query-audit.md)
- Google/Naver OAuth2 로그인
- 웹 `HttpOnly` JWT Cookie와 모바일 Bearer JWT
- 로그인 기기별 세션 조회·원격 로그아웃, Refresh Token 회전과 이전 토큰 폐기. [클라이언트별 갱신 조건](#웹과-모바일-인증)
- 메일 인증을 거친 비밀번호 변경
- 휴대폰 번호, 프로필 공개 범위 변경과 회원 탈퇴
- 팔로우/언팔로우, 팔로잉·팔로워 조회

### 게시글, 관계와 기록

- 가입 전 첫 화면에서 피드·채팅·할 일의 예시를 볼 수 있는 체험
- 사진(JPEG·PNG·GIF)과 동영상(MP4·MOV)을 합쳐 한 번에 1~10개 첨부하고 최대 8,000자의 본문을 작성합니다. 동영상만 올리거나 사진과 섞을 수 있고 유료 게시글, 임시 저장, 예약 발행, 첨부 추가에서도 지원합니다. 같은 회원의 같은 글 조회는 10분 동안 중복 집계를 제한합니다.
- 보관함에서 저장한 글의 미리보기 확인과 폴더 관리
- AWS S3에 사진과 동영상을 보관하고 게시글 삭제 시 함께 정리합니다. 동영상은 공개 범위를 바꿀 수 있도록 일반 글과 유료 글 모두 암호화합니다. 재생 요청마다 현재 열람 권한과 유료 글 구매 여부를 확인합니다.
- 일반 MP4·MOV 파일을 지원하며 코덱 변환은 하지 않습니다. 브라우저와 기기에서 재생하는 코덱이 다를 수 있습니다. 분할 스트리밍용 fMP4는 지원하지 않습니다. [업로드와 배포 설정](docs/admin-file-storage.md)
- 게시글마다 회원당 한 개의 반응과 반응한 회원 목록을 제공합니다. 하트로 좋아요를 남기고 옆의 선택 버튼으로 이모지를 고릅니다. 반응 수를 누르면 **반응한 사람들**에서 회원 목록을 봅니다. 기존 서버는 [반응 통합 절차](docs/schema-migrations.md#20261222_01-게시글-반응-통합)를 확인하세요.
- 댓글·대댓글 작성·수정·삭제와 전체 댓글 모달
- 보관함에서 개인 소장본 등록과 검색
- 작성자만 볼 수 있는 사진 일기 작성·검색·수정·삭제. 기존 일기는 [비공개 전환 절차](docs/schema-migrations.md#20261221_02-일기-비공개-전환)에 따라 이전합니다.

메인·프로필 피드는 첫 요청에 `cursor=0`을 사용합니다. 다음 요청에는 직전 응답의 `nextBefore`를 `before`로 전달하고, 기존 클라이언트와 호환되도록 `cursor=nextCursor-1`도 보냅니다. `nextCursor=0`이면 마지막 페이지입니다. `before`가 있으면 전체 건수를 다시 세지 않으므로 `totalCount`는 첫 응답의 값을 사용합니다.

### 관리자의 추천

`/recommendation`에서 **나중에 보기**, 이어보기와 시청 기록 삭제를 지원합니다. 현재 재생 위치를 메모·개인 할 일에 남기거나 채팅방에 공유할 수 있습니다.

관리자는 **관리 메뉴 → 회원·콘텐츠 → 추천 영상 설정**(`/admin/recommendation`)에서 영상을 추가하고 항목별로 수정하거나 추천을 해제할 수 있습니다. 미리 보기는 회원 목록에 공개되지 않습니다. 같은 YouTube 영상의 일반 링크와 단축 링크는 같은 영상으로 처리합니다.

로그인 후 PC에서는 왼쪽의 **관리자의 추천**을, 모바일 웹과 Android·iOS 앱에서는 하단의 **더보기 → 추천 영상**을 선택합니다. 영상은 최신 등록순으로 12편씩 표시합니다. 썸네일이나 제목을 선택하면 한 편만 음소거로 재생하고 다른 영상 목록은 화면에 남습니다. 한 편만 등록한 경우에는 메뉴를 열 때 바로 재생합니다.

회원 화면과 관리자 목록의 조회수는 서비스 안에서 재생을 시작할 때 추천 항목별로 집계합니다. 한 화면에서는 최초 재생만 세고 목록 탐색과 관리자 미리 보기는 제외합니다. 같은 회원이 30초 안에 다시 재생해도 Redis로 중복을 걸러냅니다. Redis가 일시 중단되면 화면 단위로만 중복을 방지합니다. 누적 조회수는 `recommended_video.view_count`에 저장하며 항목을 수정해도 유지됩니다. YouTube와 Vimeo는 플레이어에서 재생 신호를 받을 수 있을 때 집계합니다.

YouTube(Shorts 포함), Vimeo, MP4·WebM·M4V 파일의 HTTPS 주소를 지원합니다. 제목과 HTTPS 썸네일 주소는 선택 사항입니다. 생략하면 영상 ID 또는 파일명과 YouTube 썸네일 또는 기본 표지를 사용합니다. 모든 회원이 원본 링크를 볼 수 있으므로 공유 가능한 주소를 사용하세요. 외부 서비스의 퍼가기 설정과 기기에서 지원하는 파일 형식에 따라 재생이 제한될 수 있습니다.

추천 목록과 나중에 보기에는 썸네일 오른쪽 아래에 영상 길이를 표시합니다. 관리자가 미리 보기에서 확인하거나 직접 입력한 길이는 초 단위로 저장합니다. [기존 영상의 길이 확인과 YouTube 자동 조회 설정](docs/mobile-features-and-recovery.md)을 참고하세요.

MySQL 스키마를 수동 관리한다면 배포 전에 [추천 영상 목록 SQL](src/main/resources/db/mysql/V20261215_02__recommended_video_list.sql)과 [영상 길이 SQL](src/main/resources/db/mysql/V20261217_02__recommended_video_duration.sql)을 순서대로 적용합니다. `spring.jpa.hibernate.ddl-auto=update` 환경은 서버 기동 시 기존 고정 ID 테이블을 자동으로 전환하고 길이 열을 추가합니다.

### 개인 메모

- 일반 회원과 관리자 모두 `/memos`에서 본인 메모를 관리합니다. 작업실에서 공유 범위를 지정한 메모는 해당 권한에 따라 열람할 수 있습니다.
- 웹 메모에서는 빈 줄의 `/` 또는 **＋ 블록**으로 블록을 추가합니다. 본문에서 직접 체크하고 표와 마감일을 편집할 수 있습니다. **⠿** 메뉴로 블록 유형과 순서를 바꾸고 **원문 편집**으로 전환할 수 있습니다. [블록 편집 방법](docs/member-studio.md#블록과-템플릿)
- 1초 디바운스 Redis 임시 저장, 10초 유휴 또는 최대 60초 후 DB 반영 대상 처리
- 고정·색상 즉시 반영, 수동 DB 저장, 버전 충돌·응답 유실·장애 재시도 처리
- 배포 전 Redis 영속화/삭제 정책과 DB 변경 사항은 [개인 메모 운영 안내](docs/memo-service.md) 참고

### 내 기록과 할 일

- PC의 **내 기록** 또는 모바일의 **더보기 → 내 기록**에서 메모, 일기, 주간 회고, 월간 회고를 엽니다. 일기는 본인만 볼 수 있습니다. 공유 메모·폴더·휴지통은 **내 작업실 → 보관함 → 메모 관리**에 있습니다.
- 할 일의 시작일·마감일·반복 일정을 설정하고 기한별로 조회합니다. 담당 그룹 할 일과 집중 타이머도 같은 화면에서 사용할 수 있습니다.
- 주간 회고에서 그 주에 완료한 할 일과 작성한 다이어리 조회. [할 일 화면과 API](docs/todo-service.md)

### 여러 기기의 채팅과 통화

- 웹과 앱은 같은 채팅방을 사용합니다. 기기별 알림·전화 수신 설정, 입력 중 표시, 초안 저장과 변경 이력 동기화를 지원합니다.
- 채팅방 상세에서 나만 보는 별명을 설정할 수 있습니다. 방장과 부방장은 단체방 공통 제목을 변경할 수 있습니다. 둘 다 비워 두면 상대방 이름 또는 `민지, 지훈 외 2명`처럼 참여자 이름이 표시됩니다. 별명, 공통 제목과 목록에서 생략된 참여자 이름으로도 검색할 수 있습니다.
- 채팅방 자료함에서 사진과 링크를 모아 봅니다. 첨부 파일은 1 MiB씩 나눠 보내고 전송이 끊기면 저장된 위치에서 이어 보냅니다. 파일당 최대 100 MiB이며 완료한 파일은 14일간 보관합니다.
- 통화 중 다른 기기로 이어받거나 같은 방의 진행 중인 통화에 다시 참여할 수 있습니다. 지원하는 브라우저에서는 영상 통화 중 화면을 공유하고 종료하면 카메라로 돌아갑니다.
- 음성·영상 통화 중 웹에서 **채팅 보기**, 앱에서 **채팅**을 누르면 통화를 유지한 채 같은 방의 메시지를 읽고 답장할 수 있습니다. **듣기만**으로 참여해도 사용할 수 있습니다. 웹에서는 **통화 크게**, 앱에서는 상단 통화 바를 눌러 전체 통화 화면으로 돌아갑니다.
- 수신 화면이나 진행 중인 통화에서 **듣기만**을 선택하면 마이크·카메라 권한을 요청하지 않습니다. 음성 통화에 필요한 마이크나 영상 통화에 필요한 마이크·카메라를 사용할 수 없을 때도 자동으로 듣기만 참여합니다. 상대방의 음성과 영상은 그대로 받을 수 있습니다. 브라우저가 자동 재생을 막으면 **소리 재생**을 누르세요.
- 앱 연동 전 `GET /api/mobile/capabilities`에서 `chatSync`, `chatFiles`, `callHistory` 등 서버 지원 기능을 확인합니다. [iOS·Android·Mac 연동 절차](docs/chat-clients.md) · [모바일 API 명세](docs/mobile.openapi.json)

### 채팅과 알림

- 그룹·1:1 채팅방 생성, 방 목록과 이전 메시지 조회, 재접속 후 누락 메시지 복구
- STOMP 메시지 전송, 동일 ID로 텍스트 재전송과 저장 확인
- 메시지 인용, 투표, 이미지, 수정, 나에게/모두에게 삭제
- Redis 기반 채팅방 접속·읽음 상태
- MySQL outbox, Kafka 배치 소비와 WebSocket 전달
- 웹 SSE와 앱 푸시 알림, 미확인 수와 그룹별 조회, 기기 간 읽음 동기화
- `/api/notification/history`는 기간과 관계없이 미확인 알림을 먼저 보여주고, 이어서 선택한 기간(최근 24시간·일주일·한 달·전체)의 읽은 알림을 보여줍니다. 한 번에 최대 30건씩 조회하며 읽은 알림도 직접 삭제하기 전까지 보관합니다.
- 1:1·그룹 WebRTC 음성 통화, 수신 알림, 음소거·입출력 장치 선택과 강제 종료

### 신고, 제재, 상소와 관리자

- **고객센터**에서 내 신고·금칙어 신청·버그 신고의 처리 내역과 제재·상소 내역 확인
- 게시글·댓글·회원 등 대상 신고와 중복 신고 방지
- 신고 처리 상태, 관리자 메모, 경고·일시정지·차단 제재 이력
- 접수 대기 중인 본인 신고 취소
- 회원의 본인 제재 조회와 상소 제출, 관리자의 상태별 상소 조회
- 내 신고 내역에서 금칙어 신청 및 취소, 관리자 신고 접수 내역에서 검토·반려·위험도별 승인. 배포 전 [신고 확장 절차](docs/schema-migrations.md#20261221_03-금칙어-신청-통합)를 확인하세요.
- 대시보드에서 미확인 장애, 접수 대기 신고, 로그인 일시 잠금, 직전 실행에 실패한 예약 작업 확인
- 운영 도구의 이용 통계에서 일별 가입·게시글·댓글·채팅 활동과 시간대별 동시 접속자 확인
- CPU, 메모리, 디스크, JVM, 접속, outbox/dead letter, 이미지 정리 queue 표시
- 서버 장애의 요청 경로·HTTP method·IP·예외·반복 횟수 저장 및 확인 처리

### 계좌

거래에는 **서비스 내부 모의 잔액**을 사용합니다. 게시글, 후원, 더치페이와 템플릿 결제에 사용할 수 있는 계좌는 본인 명의의 활성 입출금 계좌입니다.

- 입출금, 정기예금, 적금 계좌 생성
- 입금·이체는 1만 원부터 가능합니다. 웹은 같은 요청을 재시도할 때 `operationKey`를 재사용해 중복 처리를 방지합니다.
- 계좌 이름 변경과 거래 내역 조회를 지원합니다. 완료한 입금·이체는 거래 시각부터 24시간까지 취소할 수 있습니다. 이체는 보낸 사람만 취소할 수 있고 되돌릴 잔액이 필요합니다. 원거래를 취소 상태로 바꾸고 반대 거래를 별도로 남깁니다.
- 결제, 이자, 예적금 개설·납입, 해지 정산과 이미 취소한 거래는 거래 내역에서 취소할 수 없습니다.
- 예금·적금 금리, 만기, 누적 예상 이자 표시
- 적금 월 자동이체와 잔액 부족 알림
- 예금·적금 해지 금액 미리보기와 지정 계좌로 원금·이자 정산

### 거래 승인

기본 **10만 원 이상**의 이체·유료 글 구매·후원·더치페이 납부·템플릿 구매 및 환불 승인에는 이메일 확인이 필요합니다. 기준은 `security.payment.approval-amount`로 설정합니다. 후원 수신 계좌 등록·변경·해제와 템플릿 판매 정산 계좌 지정·변경도 승인 대상입니다.

1. 서버가 `HTTP 428`과 `code=PAYMENT_APPROVAL`을 반환하면 아직 출금되지 않은 상태입니다.
2. 가입 이메일에 표시된 거래 내용과 금액을 확인합니다.
3. 5분 안에 같은 로그인 세션에서 같은 요청을 다시 보냅니다. 기존 CSRF 헤더와 요청 식별자를 유지하고 `X-Study-Payment-Code`에 6자리 승인번호를 추가합니다. [거래 승인 설정과 동작](docs/security-hardening.md#거래-승인)

### 유료 게시글

- 게시글을 작성할 때 **유료 게시글**을 켜고 구매 전 소개(최대 80자), 가격(1~1,000,000원), 정산받을 본인 입출금 계좌를 선택합니다. 기본값은 무료입니다. 저장한 뒤에는 가격, 소개, 정산 계좌가 유지됩니다.
- 피드와 프로필에서 소개와 가격을 확인하고 상세 화면에서 결제 계좌를 선택합니다. 구매자와 작성자 모두 활성 입출금 계좌를 사용하며 사이트 내부 잔액으로 결제합니다. 수수료 없이 전액을 작성자에게 지급하고 양쪽 거래 내역에 기록합니다.
- **구매한 글**(`/board/purchases`)에서 현재 열람 가능한 글을 다시 엽니다. 작성자와 구매자만 본문, 사진, 동영상, 댓글을 볼 수 있습니다. 기존 공개 범위와 삭제 정책이 적용되며, 게시글이 복구되면 기존 구매 기록으로 다시 읽을 수 있습니다. 거래 내역에서 구매를 취소할 수 없습니다.
- `GET /api/board/purchase`가 본인 입출금 계좌와 CSRF 토큰을 반환합니다. `POST /api/board/purchase`로 `boardId`, `account`, `expectedPrice`를 JSON으로 보내고 `X-XSRF-TOKEN` 헤더에 토큰을 넣습니다. 서버는 저장된 가격과 정산 계좌로 결제하며 재요청에는 기존 거래 번호와 `alreadyPurchased=true`를 반환합니다.
- 배포 전 [유료 게시글 마이그레이션](docs/schema-migrations.md#20261221_01-유료-게시글)을 확인하세요.

### 작성자 후원과 채팅방 더치페이

웹의 **계좌 → 후원 · 더치페이**(`/account/payments`)에서 보낸 후원, 받은 후원, 정산 내역과 후원 설정을 확인합니다. 본인의 활성 입출금 계좌로 모의 잔액을 주고받습니다. 결제는 즉시 처리되고 수수료는 없으며 계좌 거래 내역에서 취소할 수 없습니다.

- **후원받기**는 기본으로 꺼져 있습니다. 내 프로필 메뉴 또는 후원 설정에서 받을 계좌를 지정합니다. 수신을 끄거나 해당 계좌를 삭제하면 새 후원이 중단됩니다.
- **후원하기**는 상대의 프로필과 열람 가능한 피드·게시글에 표시됩니다. 100원·500원·1,000원 또는 직접 입력한 1~1,000,000원을 보냅니다. 선택 메시지(80자 이내)는 두 사람의 후원 내역에만 표시합니다. 후원은 유료 게시글의 열람권을 부여하지 않습니다.
- **더치페이**는 웹의 **채팅방 상세 → 더치페이** 또는 내 작업실의 모임 카드에서 시작합니다. 모임에서는 참석 응답자를 미리 선택합니다. 요청자는 실제 참여자(본인 외 1~50명), 정산 제목, 먼저 낸 총액, 받을 계좌를 확인하고 요청합니다.
- 본인도 분모에 포함하며 1인당 요청액은 1~1,000,000원입니다. 예를 들어 세 명이 10,001원을 나누면 두 명에게 각각 3,333원을 요청하고 요청자가 3,335원을 부담합니다. **요청 시에는 출금하지 않습니다.** 각자 알림이나 더치페이 내역에서 금액과 요청자를 확인한 뒤 납부합니다.
- 요청자만 전체 납부 현황을 봅니다. 미납자에게 한국 날짜 기준 하루 한 번 다시 알릴 수 있습니다. 금액이나 명단을 바꾸려면 남은 요청을 마감한 뒤 새로 요청합니다. 이미 납부한 금액은 유지됩니다. 퇴장한 사람은 그 방의 요청을 보거나 납부할 수 없고, 요청자가 방을 나간 동안에는 새 납부가 중지됩니다.
- 후원과 정산 요청은 응답이 유실돼도 같은 브라우저에서 같은 내용으로 재시도하면 기존 결과를 확인합니다. 계좌번호, 금액, 메시지 원문은 재시도용 브라우저 저장소에 남기지 않습니다. 정산 납부는 한 사람당 한 번만 처리합니다.
- 배포 전에 [후원·정산 스키마 변경](docs/schema-migrations.md#20261221_04-후원과-더치페이)을 확인하세요.

### 템플릿 스토어

- **내 작업실 → 프로젝트 → 템플릿**에서 소개, 판매가(1~1,000,000원), 정산 계좌를 지정합니다. **스토어**에서 이름·소개·판매자로 검색하고 복제할 할 일 수와 기간, 리뷰를 확인합니다.
- 구매 내역에 구매 당시 본문을 보관합니다. 판매자가 원본을 수정하거나 삭제해도 구매한 버전을 다시 열어 프로젝트로 복제할 수 있습니다. 본문이 바뀐 새 버전은 별도 구매 대상입니다.
- 구매자는 리뷰를 작성하거나 환불을 요청할 수 있습니다. 판매자가 승인하면 전액을 돌려주고 해당 버전의 열람·복제·재구매를 제한하며 리뷰를 삭제합니다. 이미 복제한 프로젝트는 유지됩니다. [판매·환불 및 신고 처리](docs/member-studio.md#템플릿-스토어)

### 옥상 놀이터

회원은 게시글 홈의 **옥상 놀이터** 또는 `/playground`에서 3D 캐릭터로 만나 대화할 수 있습니다. PC에서는 WASD·방향키, 모바일 웹에서는 조이스틱으로 이동합니다. 벤치, 옷장 거울, 함께 순서를 맞히는 색깔 발판이 있으며 대화 신고는 기존 관리자 신고함에 접수됩니다.

**옥상 클럽**에서는 영상 상영회, 공동·개인 정원, 함께 집중하기와 친구 대전 관전을 이용할 수 있습니다. 단체 사진은 미리보기에서 저장하거나 게시글 작성 화면으로 가져올 수 있습니다. [옥상 운영 규칙](docs/member-studio.md#옥상-운영-규칙)

<details>
<summary>접속과 위치 저장, 음성 참여, 캐릭터 꾸미기</summary>

옥상 한 곳의 정원은 8명이며 운영 서버 한 인스턴스가 실시간 이동을 처리합니다. 서버는 이동 중 바뀐 좌표와 방향을 약 3초마다 DB에 저장하고, 퇴장할 때 마지막 위치를 저장합니다. 다시 입장하면 같은 자리와 방향으로 돌아옵니다. 앉았던 벤치를 다른 회원이 사용 중이면 벤치 앞에 서고, 첫 방문이거나 저장된 위치에 들어갈 수 없으면 입구에서 시작합니다.

옥상 텍스트 대화는 전송 당시 캐릭터 이름과 함께 DB에 저장합니다. 입장하면 최신 100건을 보여주고, 위로 스크롤해 목록 맨 위까지 약 10건이 남으면 그 이전 대화를 최대 100건 더 불러옵니다. 회원이 탈퇴하면 그 회원이 남긴 옥상 대화도 삭제됩니다. 로그인 쿠키와 기존 채팅 출처 설정을 사용하며 리버스 프록시에서 `/ws/playground`의 WebSocket 업그레이드를 전달해야 합니다.

**음성 참여**를 누르고 마이크를 허용하면 같은 옥상에서 참여한 회원끼리 음성으로 대화합니다. 웹에서 **듣기만**을 누르면 마이크 권한 요청 없이 참여합니다. 마이크를 사용할 수 없거나 권한을 거부한 경우, 대화 중 마이크가 끊긴 경우에도 상대방의 음성을 계속 들을 수 있습니다. 마이크를 음소거하거나 음성 채팅에서 나간 뒤에도 캐릭터를 움직이고 글을 쓸 수 있습니다. 연결 신호는 옥상 WebSocket으로 교환하고 음성은 기존 채팅방의 STUN·TURN 설정을 이용해 WebRTC로 전달합니다. 옥상을 떠나거나 연결이 끊기면 마이크와 상대방 연결을 정리합니다.

내 옷장에서 외형과 캐릭터 이름을 회원별로 저장합니다. 야구 모자, 동그란 안경, 미니 백팩은 각각 선택하거나 해제할 수 있습니다. 체크한 액세서리는 미리보기와 옥상 캐릭터에 함께 표시됩니다. 이름을 비워 저장하면 프로필 공개 설정에 따른 기본 이름으로 돌아갑니다. 스키마를 직접 관리하는 환경에서는 배포 전에 옥상 관련 SQL을 순서대로 적용합니다. [아바타 테이블 생성](src/main/resources/db/mysql/V20261211_01__playground_avatar.sql) · [캐릭터 이름 추가](src/main/resources/db/mysql/V20261211_02__playground_character_name.sql) · [대화 테이블 생성](src/main/resources/db/mysql/V20261211_03__playground_message.sql) · [위치·방향 열 추가](src/main/resources/db/mysql/V20261211_04__playground_avatar_position.sql) · [액세서리 조합 열 추가](src/main/resources/db/mysql/V20261211_05__playground_accessories.sql)

**내 옷장 → 색상표 · RGB**에서 피부, 머리, 상의, 하의, 운동화 색을 각각 바꿀 수 있습니다. 24개 색상표에서 고르거나 색상 코드를 눌러 기기의 색상 선택기를 열고, R·G·B에 0~255 사이의 정수를 직접 입력할 수도 있습니다. **기본색으로**를 누르면 선택한 부위만 원래 색으로 돌아갑니다. **캐릭터 저장**을 누르면 옥상과 별빛 배틀에 같은 색이 적용됩니다. MySQL 스키마를 직접 관리하면 배포 전에 [캐릭터 색상 열 추가 SQL](src/main/resources/db/mysql/V20261216_01__playground_avatar_colors.sql)을 적용합니다.

</details>

**별빛 배틀**에서 몽실이와 연습하거나 다른 회원에게 1대1 대전을 신청할 수 있습니다. 매 턴 30초 안에 기술을 고르면 서버가 양쪽의 행동을 동시에 처리합니다. 최대 12턴까지 진행하며, 체력이 같으면 무승부입니다. 배틀 진행 상황은 옥상에 접속한 동안만 유지됩니다.

<details>
<summary>별빛 배틀 속성·고유기와 상성표</summary>

옥상에 처음 입장할 때 서버가 여섯 속성 중 하나를 무작위로 정해 `playground_avatar.battle_element`에 저장합니다. 기존 캐릭터도 다음 접속 때 한 번만 배정합니다. 옷이나 이름을 바꿔도 그대로 유지되며, 연습 상대 몽실이는 매 경기 새로 정합니다. MySQL 스키마를 직접 관리하면 배포 전에 [속성 열 추가 SQL](src/main/resources/db/mysql/V20261214_02__playground_battle_element.sql)을 적용합니다.

| 속성 | 고유기 | 기본 효과 | 강한 상대 | 약한 상대 |
| --- | --- | --- | --- | --- |
| 물 | 치유의 파도 | 피해 18, 명중 시 체력 12 회복 | 불·흙 | 전기·풀 |
| 불 | 불꽃 씨앗 | 명중한 턴부터 화상 피해 10씩 3회 | 공기·풀 | 물·흙 |
| 흙 | 대지 울림 | 피해 24, 장막을 만나면 반사 없이 32 | 불·전기 | 물·공기 |
| 공기 | 돌개바람 | 피해 22, 상대가 별을 쓰면 36 | 흙·풀 | 불·전기 |
| 전기 | 별빛 번개 | 피해 24, 명중 시 상대가 행동한 뒤 남은 별 1개 차감 | 물·공기 | 흙·풀 |
| 풀 | 가시덩굴 | 피해 22, 같은 턴의 상대 회복 차단 | 물·전기 | 불·공기 |

고유기는 별 1개를 쓰며 연속으로 쓸 수 없습니다. 유리하면 피해가 20% 늘고 불리하면 20% 줄며, 매번 정수로 반올림합니다. 공통 기술과 회복량은 상성의 영향을 받지 않습니다. 달빛 장막은 새 화상을 막지만 이미 걸린 화상은 남습니다. 화상은 중첩되지 않습니다. 상성표를 열어도 턴 제한 시간은 계속 흐릅니다.

**옥상 놀이터 → 배틀 → 상성표**를 열면 강한 속성에서 약한 속성으로 화살표가 이어집니다. 속성을 누르면 유리한 상대는 초록색 실선으로, 불리한 상대는 주황색 점선으로 표시됩니다. 가운데 **전체**를 누르면 여섯 속성의 관계가 다시 보입니다.

</details>

### 골목 끝

`/alley`에서 로그인 없이 별도 3D 게임을 실행할 수 있습니다. Gradle의 `bundleAlley`가 [게임 소스](src/main/games/alley)의 화면·스크립트·소리를 단일 HTML로 묶고 `processResources`가 이를 포함합니다.

`/sauna`에서는 로그인 없이 때부자를 실행할 수 있습니다. [단일 HTML](src/main/games/sauna.html)에 Ruffle과 게임이 포함되어 있으며 서버용 사본에만 공통 버전 확인 스크립트를 추가합니다.

## 시스템 아키텍처

![Outbox 기반 채팅과 WebRTC 음성 통화 아키텍처](docs/chat-architecture.svg)

```text
Thymeleaf 웹 · iOS / Android 앱 · Mac 채팅 클라이언트
  └─ HTTP API · STOMP / WebSocket · SSE
      └─ Spring Boot
          ├─ MySQL       회원, 게시글, 프로젝트, 계좌 원장, outbox
          ├─ Kafka       채팅, 웹 알림·기기 푸시, 활동 이벤트
          ├─ Redis       접속·통화 상태, 초안, 읽음 동기화, 추천·검색 캐시
          ├─ S3          이미지, 별도 비공개 관리자 파일
          └─ 파일 저장소  채팅방 분할 전송 파일

통화 참여자 ↔ WebRTC 직접 연결 또는 Coturn 중계 ↔ 상대 참여자
```

### 저장소별 책임

| 구성 요소 | 책임 |
| --- | --- |
| MySQL | 회원·콘텐츠·개인 기록·프로젝트와 권한, 채팅·알림, 신고·제재, 계좌·결제 원장, Refresh Token, outbox와 활동 집계 원본을 저장합니다. |
| Redis | 로그인·요청 제한, 채팅방 접속 상태, 통화 상태와 TTL, 메모 초안, 알림 Pub/Sub, 검색 기록·순위와 공동 편집자 표시를 처리합니다. |
| Kafka | 채팅은 `roomId`를 키로 같은 파티션에 보냅니다. 알림은 웹과 푸시 소비자 그룹으로 분리하고 활동 분석은 Kafka Streams로 처리합니다. |
| AWS S3 | 게시글 동영상과 서비스 이미지는 일반 버킷에 보관하고, 관리자 전용 파일은 별도 버킷에 보관합니다. |
| 채팅 파일 저장소 | 분할 전송한 첨부 파일을 `chat.files.root` 아래에 보관합니다. 여러 서버를 쓰면 같은 영구 볼륨을 연결합니다. |
| Coturn | 참여자 간 WebRTC 직접 연결이 어려울 때 음성·영상·화면 공유 트래픽을 중계합니다. |

서버 코드는 `src/main/java/spring/study` 아래 도메인별 패키지에 있습니다. HTTP 요청은 대체로 Controller → Facade → Service → Repository 순서로 처리합니다. `src/main/resources` 아래의 `templates`와 `static/js`에 Thymeleaf 화면과 JavaScript가 있습니다.

Facade 이름으로 응답 용도를 구분합니다.

| 용도 | 이름 | 책임 |
| --- | --- | --- |
| Thymeleaf 화면 | `*ViewFacade` | `Model`에 화면 데이터를 채우고 템플릿 이름이나 리다이렉트 경로를 반환합니다. |
| 웹·모바일 API | `*ApiFacade` | `ResponseEntity`, 응답 DTO, 스트림 등 API가 사용할 결과를 만듭니다. |
| 공통 업무·백그라운드 처리 | `*Facade` | 금칙어 검사, 정기 이체, 만료 세션 정리처럼 응답 형식과 무관한 작업을 조율합니다. |

한 컨트롤러가 화면과 API를 모두 제공하면 핸들러별로 해당 Facade를 호출합니다. 양쪽이 같은 데이터를 쓸 때는 서비스나 컴포넌트에서 공유합니다. 예를 들어 `TodoViewFacade`와 `WeekReviewApiFacade`는 `WeekReview`에서 같은 기간의 할 일과 일기를 조회합니다. `DomainLayerArchitectureTest`는 Facade 간 호출과 화면·API 타입 혼용을 검사합니다.

거래 취소 가능 여부는 `CancellationEligibility`가 내역 표시와 실행 시점에 같은 기준으로 판정합니다. 이체·결제·정산·취소는 계좌번호 순으로 잠그고 `LockedAccounts`의 `source`와 `target`으로 실제 자금 이동 방향을 구분합니다. 일기 화면과 API는 `DiaryService.findPage`를 공유합니다.

### 웹과 API의 공통 처리

공통 응답 형식을 사용하는 API Facade에서는 맵에 `ApiResponses.ok` 또는 `ApiResponses.status`를, DTO에 `ApiResponses.object`를 사용합니다. `AppealApiFacade.context()`처럼 `Cache-Control: no-store`를 설정하고 기존 필드와 같은 위치에 `result`를 둡니다. 기본값은 성공 시 `10`, HTTP 오류 시 `-10`입니다. 기존 `result`가 ID, 건수, 업무별 코드인 경우 그 값을 유지합니다. 배열, 숫자, 파일, 스트림, 본문 없는 응답은 그대로 반환합니다.

| 작업 | 재사용할 코드 | 동작 |
| --- | --- | --- |
| 로그인이 필요한 API | `JwtManager.requireMember()` | 로그인 정보가 없거나 차단된 회원이면 `GlobalExceptionHandler`가 HTTP 401과 `result=-10`을 반환합니다. |
| 비로그인 화면과 별도 응답이 있는 경로 | `JwtManager.getLoginMember()` | 회원이 없으면 `null`을 반환합니다. 각 경로에서 로그인 후 돌아갈 주소나 응답을 결정합니다. |
| 회원 메뉴 | `MemberNavigation.addTo(model, viewer)` | 현재 로그인한 회원의 이메일과 프로필을 메뉴에 전달합니다. 조회 대상은 별도 모델 속성으로 전달합니다. |
| 게시글·댓글·답글·채팅 입력 | `ModerationFacade.validate`, `ModeratedContent` | 수정 권한을 먼저 확인하고, 금칙어 검사 결과를 각 API의 응답 코드와 문구로 변환합니다. |
| 화면 리소스 | `fragments/common` | Bootstrap을 사용하는 화면은 `bootstrapStyles`, jQuery와 Bootstrap 스크립트가 모두 필요한 화면은 `bootstrapScripts`를 포함합니다. 공통 CSS만 필요하면 `commonStyles`를 씁니다. |
| 게시글 피드·상세·프로필 | `fragments/board-feed`, `fragments/board-modal` | `styles`와 `interactions`에서 댓글·반응·공유에 필요한 리소스를 함께 관리합니다. 프로필만 `withFollow=true`로 팔로우 모달을 추가합니다. |
| 모바일 로그인 | `MobileAuthApiFacade`, `LoginSessions` | 비밀번호와 OAuth 인증 후 같은 절차로 세션을 시작합니다. 관리자는 추가 인증을 마쳐야 로그인 시각과 접속 상태를 갱신합니다. |
| 팔로워·팔로잉·게시글 반응 | `FollowService.followingByRow`, `fragments/member-list`, `js/member/list.mjs` | 현재 페이지의 회원 ID로 팔로우 여부를 조회합니다. 응답의 키는 각 목록의 행 ID입니다. 화면과 모달은 페이지 조회와 취소 처리를 공유합니다. |

### 웹 화면 구성

게시글 상세는 Thymeleaf가 본문과 첨부 목록을 내려줍니다. 동영상은 재생을 선택할 때 불러옵니다. 결제 전에는 서버가 미리보기와 결제 정보만 제공합니다. 피드와 프로필 모달은 [게시글 공통 조각](src/main/resources/templates/fragments/board-feed.html)을 `<template>`으로 받아 [카드 모듈](src/main/resources/static/js/board/card.mjs)에서 데이터를 채웁니다. 갤러리나 저장·공유 버튼을 변경할 때는 상세와 목록 양쪽을 확인합니다.

공통 스크립트는 `fragments/common :: clientScripts`에서 먼저 읽습니다. 일반 스크립트와 ES 모듈 모두 `StudyClient`와 `StudyUI`를 사용할 수 있습니다. 화면별 진입점에서는 필요한 기능만 `import`하고, 각 화면이 조회 조건과 표시할 내용을 결정합니다.

| 필요한 동작 | 공통 모듈 | 사용 방법 |
| --- | --- | --- |
| 서버 요청 | [client.js](src/main/resources/static/js/core/client.js) | `getJson`은 HTTP 오류와 음수 `result`를 검사합니다. 응답 코드를 직접 처리할 때는 `request`를 쓰고 JSON을 보낼 때는 `jsonBody`에 값을 전달합니다. `retryBurst`를 켠 GET만 서버의 1초 제한에 한 번 재시도합니다. |
| 검색과 화면 표시 | [ui.js](src/main/resources/static/js/core/ui.js) | `bindListSearch`로 입력·제출·지우기를 연결하고 `StudyClient.latestRead()`로 이전 조회를 취소합니다. 반복 행은 `clone`으로 복제하거나 `el`로 만들고 사용자 입력은 텍스트로 표시합니다. |
| 목록 조회 | [cursor-list.mjs](src/main/resources/static/js/core/cursor-list.mjs) · [pagination.mjs](src/main/resources/static/js/core/pagination.mjs) | 피드·회원·댓글 목록은 스크롤, 더 보기, 실패한 페이지 재시도를 공유합니다. 신고·상소·거래 내역에서는 페이지 번호로 이동합니다. |
| 입력과 제출 | [forms.mjs](src/main/resources/static/js/core/forms.mjs) | 입력 길이와 안내 문구를 갱신합니다. `bindSubmit`은 유효성 검사를 통과한 뒤 전송이 끝날 때까지 중복 제출을 막습니다. |
| 뒤로 가기와 탭 이동 | [history-modal.mjs](src/main/resources/static/js/core/history-modal.mjs) · [router.mjs](src/main/resources/static/js/core/router.mjs) | 댓글·반응·팔로우 목록은 방문 기록에 따라 모달을 엽니다. 작업실과 관리자 탭은 해시를 기준으로 전환하며 늦게 도착한 이전 탭의 응답을 건너뜁니다. |

## Redis와 Kafka의 역할

**친구 두 명이 있는 채팅방에 공개 게시글을 공유하면** 두 사람의 대화창에 같은 메시지가 표시됩니다. 한 명이 휴대폰으로 방의 최신 메시지를 보고 있고 다른 한 명은 자리를 비웠다면, 서버는 자리를 비운 친구에게만 별도 채팅 알림을 만듭니다. 공유한 글은 인기 순위 집계에도 반영됩니다.

[채팅 전송 코드](src/main/java/spring/study/chat/facade/ChatSendApiFacade.java)는 **Redis**에서 기기별 접속 상태를 확인합니다. 메시지와 필요한 알림, 발행할 이벤트를 **MySQL**에 함께 저장한 뒤 **Kafka**를 통해 채팅 전달, 알림 전송, 활동 분석을 각각 처리합니다.

```text
게시글 공유 → MySQL 커밋 → outbox 발행
  ├─ topic              TALK + 게시글 ID → 채팅방 WebSocket
  ├─ topic2             수신자별 채팅 알림
  │   ├─ 웹 소비자     → Redis Pub/Sub → 각 서버에 연결된 브라우저로 SSE 전송
  │   └─ 푸시 소비자   → 방별 무음·방해 금지·기기 설정 확인 → 기기 푸시
  └─ study.activity.v1  Kafka Streams → MySQL 활동 이력 → Redis 집계 갱신
      ├─ TALK          → 활동 중인 채팅방 수와 시간대별 전송량 집계
      ├─ SHARE         → 인기 글 점수에 10점 반영 (집계 기간 내 같은 회원·글당 한 번)
      └─ NOTIFICATION  → 알림 발행 요청 수 (알림을 만든 경우)
```

### Kafka가 처리하는 이벤트

| [토픽](src/main/java/spring/study/kafka/config/KafkaTopics.java) | 파티션 키 | 이벤트와 처리 결과 |
| --- | --- | --- |
| `topic` | 채팅방 ID | 같은 방의 입장·퇴장(`ENTER`, `QUIT`), 대화·답장·게시글 공유(`TALK`), 사진(`IMAGE`)을 같은 파티션으로 보냅니다. [채팅 소비자](src/main/java/spring/study/kafka/component/MessageConsumer.java)가 배치로 저장 상태를 확인하고 방 구독자에게 전달합니다. |
| `topic2` | 수신 회원 ID | 반응·댓글·답글·팔로우, 채팅·통화, 모임·그룹 할 일, 거래, 관리자 알림을 처리합니다. 웹과 푸시 소비자 그룹은 각각 최신 상태를 조회합니다. 푸시 그룹은 [기기별 전송 조건](src/main/java/spring/study/notification/push/PushDelivery.java)에 맞는 알림만 보냅니다. |
| `study.activity.v1` | 회원·글·방·신고·거래별 키 | [Kafka Streams](src/main/java/spring/study/activity/ActivityStream.java)가 활동 22종을 읽습니다. 이를 바탕으로 인기 글과 개인 추천, 검색 자동완성, 활동 달력, 관리자 통계와 검토 알림을 제공합니다. |

<details>
<summary>활동 이벤트 22종과 서비스에서 쓰이는 곳</summary>

| 활동 | 이벤트 이름 | 활용 |
| --- | --- | --- |
| 가입·로그인 | `SIGNUP`, `LOGIN` | 활성 회원, 전일 재방문, 가입 후 글을 쓴 회원 수 |
| 글 작성·수정 | `BOARD`, `EDIT` | 공개 무료 게시글의 검색어 색인 갱신 |
| 조회·반응·댓글 | `VIEW`, `LIKE`, `UNLIKE`, `COMMENT`, `REMOVE_COMMENT` | 인기 점수와 개인 관심도 계산, 반응 취소·댓글 삭제 반영 |
| 저장·공유 | `SAVE`, `UNSAVE`, `SHARE` | 북마크 추가·취소와 채팅방 공유를 추천에 반영 |
| 대화·사진 | `TALK`, `IMAGE` | 최근 1시간의 활동 채팅방·작성자 수, 24시간 전송 추이 |
| 개인 기록 | `TODO`, `DIARY`, `MEMO` | 할 일 완료, 일기·메모 생성 횟수와 활동일 |
| 신고 | `REPORT`, `CLOSE_REPORT` | 동일 대상에 집중된 신고 감지, 처리·반려·취소된 신고 제외 |
| 이체·결제 | `TRANSFER`, `REVERSE` | 단시간 반복 거래와 거래 상대 수 집계, 취소된 거래 제외 |
| 알림 | `NOTIFICATION` | 알림 발행을 요청한 횟수 집계 |

[활동 이벤트](src/main/java/spring/study/activity/Activity.java)에는 이벤트 ID, 버전, 종류, 발생 시각과 내부 식별자만 담습니다. 채팅·일기·메모 본문이나 계좌번호·금액은 이 토픽에 넣지 않습니다.

</details>

**푸시 전송만 실패했다면** 웹 알림을 다시 보내지 않고 푸시만 재처리할 수 있습니다. 최종 소비 실패는 채팅 `topic.DLT`, 웹 알림 `topic2.DLT`, 기기 푸시 `topic2.push.DLT`, 활동 분석 `study.activity.v1.DLT`에 나눠 보관합니다. 관리자는 `/admin/kafka`에서 [발행 전 실패와 소비 실패](#kafka-outbox-복구-정책)를 구분해 복구합니다.

**[활동 집계 복구](src/main/java/spring/study/activity/ActivityReplay.java)** 작업은 Kafka에 남아 있는 이벤트 중 처리가 끝난 구간을 다시 읽습니다. 실시간 소비 위치를 그대로 유지하면서 누락된 활동을 복원하고, 현재 게시글로 검색어 색인을 다시 만듭니다. 이 과정에서 거래를 실행하거나 관리자 검토 알림을 다시 보내지 않습니다.

### Redis가 전달하는 실시간 이벤트

Redis Pub/Sub는 **현재 채널을 구독 중인 서버**에 변경을 알립니다. 채널에는 과거 이벤트가 남지 않습니다. 재접속한 기기는 미수신 메시지 API로 채팅을 복구하고, 웹 알림은 SSE 연결을 맺은 서버의 [메모리 캐시](docs/notification-read-cache.md)에서 읽지 않은 항목을 다시 받습니다. 전체 알림 이력과 읽음 상태는 MySQL에 보관합니다.

| 채널 | 발행 시점 | 구독 서버가 하는 일 |
| --- | --- | --- |
| `notification-events` | Kafka 웹 소비자가 새 알림이나 갱신된 알림을 처리할 때 | 해당 회원의 SSE 연결로 알림을 보냅니다. |
| `notification-read-events` | 단건·그룹·전체 읽음 처리나 알림 삭제가 DB에 커밋될 때 | Kafka를 거치지 않고 서버별 알림 캐시와 연결된 브라우저 탭에 읽음 범위와 시각을 전파해 이전 알림이 다시 뜨는 것을 막습니다. |
| `study:chat:cluster:v1` | 채팅방 메시지·수정·삭제·투표 갱신이나 통화 신호를 보낼 때 | 다른 서버에 연결된 방 구독자나 통화 대상 기기로 전달합니다. 통화 미디어는 WebRTC로 흐릅니다. |
| `study:chat:cluster:v1:session-revoked` | 기기 세션 폐기가 DB에 커밋될 때 | 다른 서버에 남아 있는 해당 세션의 WebSocket·SSE 연결을 종료합니다. |

웹 알림은 [Lua 스크립트](src/main/java/spring/study/notification/component/NotificationRealtimePublisher.java)에서 중복 검사와 발행을 한 번에 처리합니다. 구독 서버가 있을 때만 전달 표시를 남깁니다. 채팅과 세션 종료 채널은 [다중 서버 중계](src/main/java/spring/study/chat/config/ChatClusterConfig.java)를 켰을 때의 기본 이름입니다.

### Redis로 관리하는 상태와 집계

| 기능 | Redis 활용 방식 | 서비스에서의 효과 |
| --- | --- | --- |
| [채팅방 접속](src/main/java/spring/study/chat/service/ChatPresenceService.java)·통화 | Sorted Set에 기기별 접속 만료 시각을 기록하고 Lua로 통화와 참여자 상태를 함께 갱신합니다. | 최신 메시지를 보고 있는 기기를 구분하고, 한 회원이 두 통화에 동시에 참여하는 것을 막습니다. |
| [메모 자동 저장](docs/memo-service.md) | 초안과 DB에 반영할 시각을 Lua로 함께 저장하고 Sorted Set에서 반영할 차례가 된 메모를 찾습니다. | 입력이 10초 멈추거나 첫 변경 후 60초가 지나면 DB 반영 대상이 됩니다. 미반영 초안에는 만료 시간을 두지 않습니다. |
| [공동 편집](src/main/java/spring/study/studio/project/ProjectEditors.java) | 프로젝트별로 편집 중인 탭을 기록하고 35초간 갱신이 없으면 표시에서 제외합니다. | 누가 편집 중인지 보여 주고 저장 충돌은 DB 버전으로 판정합니다. |
| [인기 글·개인 추천](src/main/java/spring/study/activity/DiscoverPosts.java) | 기간별 상위 300개 글을 Sorted Set에 45초간 캐시하고 활동이 바뀐 글 ID를 Set에 모읍니다. | 캐시가 유효하면 다음 조회 때 변경된 글의 점수만 다시 계산합니다. 반응·저장 취소도 반영합니다. |
| [검색 기록과 인기 검색어](src/main/java/spring/study/activity/SearchMemory.java) | 최근 기록은 List에 담고, 인기 검색어는 Set으로 중복을 거른 뒤 Sorted Set으로 순위를 매깁니다. | 최근 기록은 저장을 켠 회원에게만 제공합니다. 인기 검색어에는 같은 회원이 같은 날 검색한 단어를 한 번만 반영합니다. |
| [팔로우 추천](src/main/java/spring/study/activity/PeopleDiscovery.java) | `SINTERCARD`로 두 회원이 공통으로 팔로우하는 공개 계정 수를 셉니다. | 공통 관심사가 많은 후보를 먼저 추린 뒤 DB에서 공개 여부와 숨김·차단 상태를 다시 확인합니다. |
| [예약 게시글](src/main/java/spring/study/studio/social/PostScheduler.java) | 2분짜리 분산 잠금으로 여러 서버가 같은 발행 작업을 동시에 시작하는 경우를 줄입니다. | 게시 직전에는 DB에서 해당 행을 잠그고 예약 시각과 상태를 다시 확인합니다. |
| [활동 통계와 달력](src/main/java/spring/study/activity/ActivitySignals.java) | 활동 저장 후 HyperLogLog로 1·7·30일 활성 회원 수를 추정하고 Bitmap에 회원별 활동일을 기록합니다. | 관리자는 기간별 활성 회원 추정치를, 회원은 이번 달에 활동한 날짜를 확인합니다. 정확한 인원은 MySQL에서 집계합니다. |
| 신고·거래 집중 감지 | Lua와 Sorted Set으로 최근 5분·10분·1시간의 건수와 서로 다른 참여자 수를 추적합니다. | 예를 들어 10분 안에 같은 대상을 5명이 신고하면 검토 신호가 잡힙니다. 실제 관리자 알림은 [DB 집계](src/main/java/spring/study/activity/ActivityQueries.java)를 기준으로 보냅니다. |
| [로그인·요청 제한](#접속-경로와-로그인-보호)과 중복 방지 | Lua로 시간 구간별 요청 수를 검사하고 만료 키로 중복 조회를 거릅니다. | 여러 기기의 요청을 회원별로 합산합니다. 같은 회원의 같은 글 조회는 10분, 추천 영상 재생은 30초 동안 중복 집계를 제한합니다. |

관리자는 `/admin/redis`에서 기능별 캐시 적중률과 오류를, `/admin/kafka#activity`에서 활동 통계와 검토 대상을 확인합니다. [Redis 키별 보관 기간과 장애 대응](docs/redis-features.md) · [Kafka 집계와 복구](docs/kafka-operations.md#집계와-복구)

## 채팅 및 알림 처리 흐름

### 텍스트 메시지 저장과 전달

```text
STOMP /api/chat/message/send
  └─ ChatSendApiFacade (TALK)
       ├─ 방 참여 권한·메시지 길이·ID·금칙어 검증
       ├─ 한 MySQL 트랜잭션에서 메시지, 방 요약, outbox와 알림 저장
       └─ 커밋 후 디스패치 요청 → Kafka topic (key = roomId)
            └─ MessageConsumer → ChatMessageService.saveBatch
                 └─ 커밋된 메시지를 /sub/chat/room/{roomId}로 전달
```

- 브라우저는 텍스트와 이미지를 같은 UUID로 다시 보내고 `GET /api/chat/message/{id}/receipt`로 MySQL 저장 여부를 확인할 수 있습니다. 재접속 시 `GET /api/chat/missed`가 마지막 메시지 이후 기록을 시각·ID 순서로 반환합니다.
- Producer는 `acks=all`과 멱등 발행을 사용합니다. 채팅 소비자는 새 메시지 한 건부터 즉시 가져오며, 준비된 메시지가 여러 건이면 `chat.kafka.batch.max-records` 범위에서 배치로 처리합니다.
- Consumer는 저장된 텍스트·이미지 메시지를 재사용하고, DB에 없는 입퇴장 이벤트와 이전 버전의 메시지는 배치로 저장합니다. 같은 배치의 중복 ID와 수정·삭제된 메시지의 오래된 생성 이벤트는 걸러냅니다.
- Consumer 실패는 재시도 후 Kafka DLT에 보관하며 관리자 `/admin/kafka`에서 지연 확인·실패 재발행을 지원합니다.
- 채팅 ID와 알림 이벤트 ID로 실시간 중복 전달을 줄입니다. 알림 소비자는 DB에서 최신 상태를 확인한 뒤 전달합니다.

토픽 생성 정책, 재발행 상태, 중복 방지의 범위와 배포 설정은 [Kafka 운영 문서](docs/kafka-operations.md)를 참고하세요.

`GET /api/chat/sync`는 로그인 계정의 여러 기기에서 발생한 변경을 커서 기준으로 최대 100건씩 반환합니다. 변경 이력은 14일간 보관합니다. `reset`을 받으면 해당 방의 로컬 캐시를 비우고 다시 조회합니다. 입력 중 표시처럼 복구가 필요 없는 신호는 커서 0을 사용합니다.

텍스트와 사진 메시지는 `/ws/chat`의 STOMP destination으로 전송합니다. 게시글 공유는 `POST /api/chat/message/share-board`로 접수해 같은 채팅 발행 경로로 전달합니다. REST API는 방·메시지 조회, 저장 확인, 이미지 업로드, 수정·삭제에도 사용합니다.

### 채팅방 권한과 이미지 전송

- 웹은 `PUT /api/chat/rooms/{roomId}/membership`으로 입장을 확인하고 구독을 시작합니다. `DELETE`는 해당 방에서 나갑니다. STOMP 연결은 인증이 필요하며, 방 구독과 전달 시점에 현재 참여 권한을 확인합니다.
- 이미지 업로드는 `POST /api/chat/sendImage?roomId={roomId}`에서 로그인 회원과 방에 임시 첨부를 연결합니다. 이전 클라이언트가 방 ID를 생략하면 업로드한 회원만 자신이 참여 중인 방에서 사진을 사용할 수 있습니다.
- STOMP 이미지 메시지는 업로드에서 받은 ID를 사용합니다. 서버가 저장된 이미지 URL을 사용해 메시지와 outbox를 함께 저장하므로 같은 ID를 다시 보내도 첨부가 한 번만 반영됩니다.
- 미완료 업로드는 1시간 뒤에, 업로드 완료 후 전송하지 않은 첨부는 24시간 뒤에 정리 대상이 됩니다. S3 삭제가 실패하면 다시 시도합니다.
- 게시글은 참여 중인 채팅방에 공유할 수 있습니다. 채팅에는 게시글 ID를 저장하고, 작성자·본문 미리보기·첫 사진은 조회하는 회원의 현재 열람 권한으로 불러옵니다. MySQL 스키마를 직접 관리하는 환경에서는 배포 전에 공유 게시글 열을 추가합니다. [게시글 공유 SQL](src/main/resources/db/mysql/V20261212_01__chat_shared_board.sql)

서버가 여러 대인 경우 방 메시지와 통화 신호를 중계하려면 각 서버에서 `STUDY_CHAT_CLUSTER_ENABLED=true`를 설정하고 같은 Redis와 `STUDY_CHAT_CLUSTER_TOPIC`을 사용합니다. 단일 서버의 기본값은 꺼짐입니다. [다중 서버 연결과 점검](docs/member-studio.md#대화방-전환과-다중-서버)

### Kafka outbox 복구 정책

```text
이벤트 생성
  └─ MySQL outbox 저장
       ├─ commit 후 즉시 Kafka 발행
       └─ 실패 시 nextAttemptAt 기록
            ├─ 5초부터 최대 30분까지 지수 백오프
            ├─ 10회 실패 시 dead letter
            └─ 누락 복구용 안전 poll: 30초 → 1분 → 2분 → 4분 → 최대 5분
```

- Dispatcher는 토픽·키별로 가장 오래된 미처리 이벤트 ID를 한 번에 최대 100개 조회합니다. 한 건씩 짧은 트랜잭션으로 2분 동안 선점하고, DB 트랜잭션 밖에서 Kafka 응답을 기다립니다. 종료 시 같은 발행 토큰을 가진 작업자만 결과를 반영합니다.
- 잘못된 JSON·직렬화 오류 등은 해당 키만 재시도합니다. 같은 방의 후속 메시지는 앞선 건이 성공하거나 dead letter로 분리될 때까지 대기합니다. 프로세스 중단 시 선점 만료 후 재시도하므로 소비자는 동일 이벤트 ID의 중복 전달을 허용해야 합니다.
- 커밋 직후 발행, 실패 재시도, 안전 조회는 하나의 예약을 공유합니다. 새 이벤트가 들어오면 예약을 앞당기고, 이미 발행 중이면 완료 직후 한 번 더 확인합니다. Kafka 장애로 전체 발행을 멈춘 동안에는 새 이벤트가 들어와도 재시도 시각을 지킵니다.
- 작업이 없을수록 안전 poll 간격을 늘리고, 작업이 발견되면 초기 간격으로 돌아갑니다.
- 성공한 행은 이벤트 ID와 발행 토큰이 모두 일치할 때만 삭제합니다. `/admin/kafka`에서 **발행 전 실패**(MySQL outbox)와 **소비 실패**(Kafka DLT)를 구분합니다. 각각 `POST /api/admin/kafka/outbox-failures/{id}/replay`와 `POST /api/admin/kafka/dead-letters/{id}/replay`로 재처리합니다.

안전 조회 주기는 다음 설정으로 조정할 수 있습니다.

```properties
kafka.outbox.safety-poll-initial-ms=30000
kafka.outbox.safety-poll-max-ms=300000
```

### 알림

```text
MySQL 트랜잭션에서 Notification + KafkaOutboxEvent 저장
  └─ 커밋 후 topic2 발행 → 소비자가 DB의 최신 알림 상태 확인
      ├─ 웹   {group-id}      → Redis notification-events → 각 서버의 SSE 연결
      └─ 푸시 {group-id}.push → PushDelivery → 등록된 기기
```

- 새 알림의 웹·푸시 전송은 독립적으로 재시도합니다. 웹 실패는 `topic2.DLT`, 푸시 실패는 `topic2.push.DLT`에서 해당 채널만 재처리합니다. 전환 전 메시지는 기존 그룹이 담당해 새 푸시 그룹의 과거 알림 재발송을 방지합니다.
- `NotificationApiFacade`가 조회·읽음 API를, `NotificationRealtimeSubscriber`가 Redis 이벤트 수신을, `NotificationStreams`가 SSE 연결과 전송을 맡습니다. 읽음 변경은 `notification-read-events`로 전파합니다.
- 서버는 회원별 최대 100건을 캐시하고, 재연결할 때 읽은 알림을 건너뜁니다. 읽음 처리 시각을 보관해 늦게 도착한 이전 알림이 다시 뜨지 않도록 합니다. [읽음 상태 동기화](docs/notification-read-cache.md) · [기기 푸시 설정](docs/mobile-features-and-recovery.md)

### 활동 분석과 검색

게시글 조회·반응·댓글·저장·공유 등의 활동을 outbox에서 `study.activity.v1`으로 발행합니다. Kafka Streams가 활동을 MySQL에 기록하고 공개 글 검색어 색인과 Redis 집계를 갱신합니다. 같은 이벤트 ID는 MySQL에 한 번만 반영합니다. 활동 이력 보관 기간은 90일이고 날짜는 서울 시간을 기준으로 구분합니다.

- **인기 글** 점수는 조회 1점, 반응 3점, 댓글 5점, 저장 7점, 공유 10점입니다. 반응·저장 취소와 댓글 삭제도 반영합니다. 추천 결과를 반환하기 전에 공개 범위와 유료 여부, 숨긴 작성자를 다시 확인합니다.
- **활동 복구**는 Kafka에 남아 있고 소비가 완료된 범위의 이벤트를 다시 읽습니다. 기존 공개 글 검색어를 재생성하고 복구 중 위험 알림은 다시 보내지 않습니다. [집계와 복구 범위](docs/kafka-operations.md#집계와-복구)
- **관리자 검토** 화면에는 신고·이체·결제가 짧은 시간에 집중된 경우를 표시합니다. 거래 승인과 회원 제재는 별도 절차를 따릅니다. [Redis와 DB의 역할](docs/redis-features.md)

## 음성 통화 흐름

```text
Caller / Invitees
  ├─ STOMP /api/audio/signal
  │    └─ Spring Boot → /user/queue/audio-call
  │         └─ CALL / ACCEPT / REJECT / OFFER / ANSWER / ICE_CANDIDATE / MEDIA / HANGUP
  ├─ Redis AudioCallStateStore
  │    └─ 초대·수락·이탈 상태와 참여 세션 관리
  └─ WebRTC media
       ├─ 참여자 쌍별로 STUN을 통한 P2P 연결 시도
       └─ 실패하면 Coturn UDP/TCP relay
```

- 참여자가 2명 이상인 채팅방에서 통화를 시작할 수 있습니다. 통화 수신을 허용하고 다른 통화에 참여 중이지 않은 방 멤버를 초대합니다.
- `RINGING` 상태 TTL은 45초이며, 통화 중 상태 TTL은 12시간입니다.
- Redis Lua가 참여자별 키와 통화 상태를 원자적으로 갱신해 한 회원이 한 통화에만 참여하도록 합니다.
- 참여 세션에서 보낸 SDP·ICE는 지정된 상대 참여자에게 전달합니다. `MEDIA`로 마이크·카메라·화면 공유 상태를 알리고 `TAKEOVER`로 다른 기기에서 이어받거나 `JOIN`으로 다시 참여합니다.
- 통화 중 `KEEP_ALIVE`로 TTL을 갱신합니다. 연결이 끊기면 남은 참여자에게 이탈 또는 통화 종료를 알립니다.
- 수신자가 다른 화면에 있어도 실시간 알림과 `GET /api/chat/audio/incoming`으로 수신 통화를 복원할 수 있습니다.
- 관리자는 `DELETE /api/admin/chat/audio-call/{callId}`로 비정상 통화를 강제 종료할 수 있습니다.
- `GET /api/chat/audio/ice-servers`는 로그인 회원에게만 만료 시간이 있는 HMAC TURN 자격증명을 발급합니다.
- 음성 데이터는 Spring Boot나 Kafka에 저장하지 않으며 WebRTC P2P 또는 TURN relay로만 흐릅니다.

## 웹과 모바일 인증

웹과 앱은 같은 서버에서 로그인 세션과 권한을 확인합니다. MySQL에 기기별 Refresh Token의 `jti`와 만료 시각을 저장합니다.

| 클라이언트 | Access Token | Refresh Token | 로그인 |
| --- | --- | --- | --- |
| 웹 | `HttpOnly` 쿠키 | `HttpOnly` 쿠키 | `PATCH /api/member/login` 또는 OAuth2 리다이렉트 |
| 앱 | `Authorization: Bearer …` | 응답 본문 | `POST /api/mobile/auth/login` 또는 OAuth 교환 |

웹에서 다시 로그인하면 현재 브라우저의 Refresh Token만 교체합니다. 다른 기기의 세션은 유지됩니다. Access Token 갱신 시 웹에서는 Refresh Token의 남은 유효 기간이 하루 이내일 때, 앱에서는 매번 Refresh Token을 교체합니다. 웹과 모바일 모두 기존 토큰 폐기와 교체 토큰 저장을 한 DB 트랜잭션으로 처리합니다.

공개 요청으로 지정한 경로와 HTTP 메서드를 제외한 `/api/**`에는 로그인이 필요합니다. `/api/admin/**`에는 관리자 권한이 필요합니다. 로그인한 기기는 `/member/devices`에서 확인하고 개별 로그아웃할 수 있습니다.

비밀번호를 복구하거나 변경하면 해당 회원의 모든 기기 세션을 폐기합니다. 웹 로그아웃은 `POST /api/member/logout`으로 요청합니다. 웹 공통 스크립트가 `GET /api/member/csrf`에서 받은 토큰을 변경 요청의 `X-Study-CSRF` 헤더에 포함합니다. 유료 글 구매와 `/api/payments/**` 등 별도 CSRF 정책을 쓰는 API는 해당 기능에서 발급한 토큰과 헤더를 사용합니다.

앱에서 `GET /api/mobile/auth/oauth/{provider}`로 소셜 로그인을 시작하고, 성공 후 `POST /api/mobile/auth/oauth/exchange`로 일회용 코드를 토큰과 교환합니다. 토큰 갱신과 로그아웃은 각각 `POST /api/mobile/auth/refresh`, `POST /api/mobile/auth/logout`을 사용합니다. WebSocket은 웹과 같은 `/ws/chat`과 STOMP 경로를 사용합니다.

### 관리자 인증과 복구

1. 새 관리자 로그인은 비밀번호나 소셜 인증 후 **추가 인증**을 완료해야 세션이 발급됩니다. 웹은 `/member/login/verify`에서 `POST /api/member/admin-login`을, 앱은 `POST /api/mobile/auth/admin-login`을 사용합니다. 기존 세션 갱신 시에는 추가 인증을 반복하지 않습니다.
2. 기본 수단은 가입 이메일입니다. `/admin/recovery-codes`에서 일회용 복구 코드 10개를 먼저 발급·보관하고 인증 앱(TOTP)을 등록할 수 있습니다. 등록 후에는 인증 앱 번호를 사용합니다. 복구 코드 원문은 발급 직후에만 표시됩니다.
3. 이메일이나 인증 앱을 사용할 수 없으면 첫 인증을 마치고 최신 요청에서 5분 안에 복구 코드 하나를 입력합니다. 성공하면 사용한 코드와 해당 관리자의 기존 세션을 폐기하고 새 세션을 발급합니다.
4. 회원 차단·강제 탈퇴, 신고를 통한 일시 정지·차단, IP·이메일 영구 차단, 관리자 파일 다운로드, 복구 수단 변경은 추가 인증 후 10분 이내에만 허용됩니다. `403 ADMIN_RELOGIN_REQUIRED` 응답을 받으면 다시 로그인합니다. 토큰 갱신은 이 시간을 연장하지 않습니다.

인증 앱을 사용하려면 모든 서버에 같은 `STUDY_ADMIN_TOTP_KEY`를 주입하고 안전하게 백업합니다. 이미 등록한 계정은 키 설정을 잃어도 이메일 방식으로 자동 전환되지 않습니다. [관리자 계정 복구](docs/security-hardening.md#관리자-계정-복구) · [인증 앱 등록과 해제](docs/security-hardening.md#관리자-인증-앱-등록과-해제)

### 접속 경로와 로그인 보호

관리자 화면 `/admin/ip-blocks`에서 IPv4·IPv6 주소를 수동 차단하면 웹과 앱 전반에 즉시 적용됩니다. 과거의 반복 4xx·로그인 실패 자동 차단은 이력으로 보존합니다. 관리자가 등록했거나 이전 규칙을 확인할 수 없는 차단은 유지합니다. [프록시 설정과 오탐 확인 방법](docs/access-protection.md)에 운영 반영 순서를 정리했습니다.

웹·모바일 요청은 Redis의 슬라이딩 윈도우로 제한합니다. 같은 회원이 여러 기기에서 접속해도 회원 ID 하나로 합산하며, 비회원 요청은 신뢰 프록시 설정으로 확인한 IP에 합산합니다. 다음 한도는 최근 1초와 최근 1분에 동시에 적용됩니다.

| 대상 | 초당 | 분당 |
| --- | ---: | ---: |
| 비회원의 전체 HTTP 요청 | 10 | 120 |
| 회원의 전체 HTTP 요청 | 20 | 300 |
| 조회 API | 10 | 300 |
| 변경 API (좋아요·취소 포함) | 5 | 60 |
| WebSocket 메시지 (채팅·통화 신호·옥상 동작) | 5 | 120 |
| 채팅 파일 조각 전송·조회 (일반 조회·변경 한도 대신 적용) | 12 | 220 |

해당 요청은 전체 한도와 용도별 한도를 모두 충족해야 합니다. 검색은 초당 4회, 게시글 작성과 파일 업로드는 각각 분당 5회, 댓글·답글 작성은 합산 분당 10회, 계좌 이체·게시글 결제·후원 전송·더치페이 요청 및 납부·템플릿 구매와 환불은 합산 분당 3회입니다. 거래 승인번호 발송과 확인에는 각각 회원별 5분에 5회 한도를 적용하고, 승인이 필요한 거래는 번호 확인 후 이체 한도에 한 번 반영합니다. 사진을 첨부해 게시글을 작성하면 작성과 업로드 양쪽에 집계합니다.

웹과 앱에서 같은 계정으로 15분 안에 비밀번호 로그인을 연속 5회 실패하면, 다섯 번째 실패 시점부터 15분간 해당 계정의 비밀번호 로그인을 제한합니다. IP가 바뀌어도 합산합니다. 올바른 비밀번호로 로그인하거나 비밀번호를 재설정하면 해당 계정의 실패 횟수를 초기화합니다. 같은 IP에서 여러 계정으로 시도하는 경우에 대비해 IP별로 5분간 실패 20회, 1분간 전체 요청 30회 제한을 유지합니다. 거절된 요청은 잠금 시간을 연장하지 않습니다.

관리자 로그인에서 이메일 인증번호, 인증 앱 번호, 복구 코드의 오입력은 웹과 앱을 합쳐 계정별 5분에 5회로 제한합니다. 인증 앱을 등록하면 이메일 발송 한도와 관계없이 로그인할 수 있습니다. 등록에 쓴 번호가 아직 보인다면 인증 화면에서 새 번호를 기다렸다가 입력하세요. [관리자 인증 및 복구 절차](docs/security-hardening.md#관리자-인증-앱-등록과-해제)

소셜 로그인은 비밀번호 로그인과 별도로 제공자의 콜백 IP와 확인된 이메일에 각각 분당 5회 한도를 둡니다. 회원가입 제출과 첫 소셜 로그인의 자동 가입은 IP별 시간당 5회를 공유합니다. 인증번호 발송은 IP별·이메일별 각각 5분에 3회, 인증번호 검증은 이메일별 5분에 5회입니다. 수신 이메일을 기준으로 가입·일반 인증·상소문·비밀번호 변경 요청을 합산합니다. 인증 한도 키에는 정규화한 이메일의 SHA-256 해시를 사용합니다.

알림 SSE와 WebSocket은 각각 새 연결·재연결을 분당 10회까지 허용합니다. SSE 이벤트, WebSocket 하트비트와 서버에서 보내는 메시지는 전송 횟수에서 제외합니다. SockJS 폴링과 전송은 HTTP 요청으로 집계하고, 새 세션 생성 시에만 WebSocket 연결로 집계합니다. 앱에 포함된 정적 파일의 GET·HEAD 요청도 제외합니다.

비회원이 컨트롤러나 배포된 정적 파일에 해당하지 않는 경로를 요청하면 별도로 IP당 분당 20회까지 허용합니다. 이 한도는 등록된 경로와 기존 회원 세션에 적용되지 않습니다. HTTP 요청 한도를 넘으면 `429`와 남은 초를 나타내는 `Retry-After` 헤더를 반환합니다. Redis에서 한도를 확인할 수 없으면 `503`으로 응답합니다.

## 기술 스택

| 영역 | 구성 |
| --- | --- |
| 실행·빌드 | Java 17, Spring Boot 4.0.10, Tomcat 11.0.29, Gradle Wrapper 9.6.1 |
| 웹·인증 | Spring MVC, Thymeleaf, JavaScript, Validation, AOP, Spring Security, OAuth2 Client, JWT, BCrypt |
| 데이터 | Spring Data JPA, Hibernate JDBC 배치, MySQL 8.0, Redis 7.2, 별도 배포 도구 Flyway 11.14.1 |
| 이벤트·실시간 | Spring Kafka, Kafka Streams, Kafka·ZooKeeper, WebSocket, STOMP, SockJS, SSE, WebRTC, Coturn |
| 인프라 | Docker Compose, AWS EC2·ALB, AWS SDK for Java 2.x와 S3 |
| 검증 | JUnit, Spring Boot Test, Spring Security Test, Spring Kafka Test, H2, Node.js 테스트 러너, Chrome |

버전과 작업 정의는 [build.gradle](build.gradle), [Gradle Wrapper](gradle/wrapper/gradle-wrapper.properties), [Docker Compose](docker-compose.yml)를 기준으로 합니다.

## 실행 방법

### 사전 준비

| 목적 | 준비물과 시작 방법 |
| --- | --- |
| 코드와 테스트만 확인 | JDK 17, Node.js 22.13 이상에서 `./gradlew test`를 실행합니다. 기본 테스트는 H2를 사용하며 실제 외부 서비스를 연결할 필요가 없습니다. |
| 앱까지 컨테이너로 실행 | Docker Compose와 외부 설정을 준비합니다. [Compose 실행](#docker-compose)을 따릅니다. |
| JVM에서 앱 실행 | MySQL·Redis·Kafka를 준비한 뒤 [로컬 JAR 실행](#로컬-jar-실행)을 따릅니다. 인프라만 Compose로 띄워도 됩니다. |

`.env`와 `application.properties`, `application-oauth.properties`는 Git에서 제외합니다. 새로 받은 저장소에서는 [애플리케이션 설정](#애플리케이션-설정)을 먼저 준비합니다. **기존 DB를 연결할 때는 기동 전에 [배포 전 확인](#배포-전-확인)을 읽어 주세요.**

### Docker Compose

저장소 루트의 `.env`에 Compose가 참조하는 값을 설정합니다.

```env
MYSQL_ROOT_PASSWORD=<database-password>
STUDY_CONFIG_DIR=/path/to/study-config

TURN_SHARED_SECRET=<cryptographically-secure-random-secret>
TURN_REALM=turn.example.com
TURN_EXTERNAL_IP=<turn-server-public-ip>
WEBRTC_TURN_URLS=turn:turn.example.com:3478?transport=udp,turn:turn.example.com:3478?transport=tcp
```

`TURN_SHARED_SECRET`에는 충분히 긴 난수를 사용하고 Spring 설정과 Coturn에 같은 값을 전달합니다. `TURN_EXTERNAL_IP`는 클라이언트에서 접근할 TURN 서버의 주소입니다.

Compose는 `STUDY_CONFIG_DIR`의 디렉터리를 앱 컨테이너의 `/config`에 읽기 전용으로 마운트합니다. 경로 기본값은 `./config`입니다. 디렉터리를 만든 뒤 아래 애플리케이션 설정을 참고해 환경에 맞는 `application.properties`를 넣습니다.

```bash
docker compose config --services
docker compose up -d --build
docker compose ps
```

앱은 `http://localhost:8080`에서 엽니다. 호스트에서 JAR를 실행할 때는 `docker compose up -d db redis kafka`로 인프라만 시작합니다.

| 서비스 | Compose 내부의 앱 | 호스트에서 실행한 앱 |
| --- | --- | --- |
| MySQL | `db:3306`, DB `spring` | `localhost:3306`, DB `spring` |
| Redis | `redis:6379` | `localhost:6379` |
| Kafka | `kafka:9092` | `localhost:29092` |

호스트에 노출되는 세 포트는 루프백에 바인딩됩니다. 로컬 DB 등이 같은 포트를 사용 중이면 충돌을 해결한 뒤 실행합니다. `zookeeper:2181`은 Compose 네트워크 내부에서만 접근합니다.

### 애플리케이션 설정

JAR 빌드는 `application*.properties`, `application*.yml`, `application*.yaml`을 제외합니다. [Docker 빌드 제외 목록](.dockerignore)에는 `.env*`, `config`와 리소스 디렉터리의 애플리케이션 설정이 포함됩니다. 실제 설정과 자격 증명은 실행 환경에서 주입합니다.

아래는 외부 `application.properties`의 주요 항목입니다. `<...>` 자리에 환경별 값을 넣습니다. 빈 개발 DB를 Hibernate로 초기화할 때는 `spring.jpa.hibernate.ddl-auto=update`를 사용합니다. 기본 Compose의 Redis는 비밀번호가 없지만 `spring.data.redis.password` 항목 자체는 필요합니다.

Hibernate 7에서 MySQL 8용 클래스는 `org.hibernate.dialect.MySQLDialect`입니다. 기존 설정의 `org.hibernate.dialect.MySQL8Dialect` 값도 애플리케이션이 이 클래스로 변환해 사용합니다.

```properties
# database / redis / kafka
spring.datasource.url=<jdbc-url>
spring.datasource.username=<database-user>
spring.datasource.password=<database-password>
spring.jpa.properties.hibernate.jdbc.batch_size=100
spring.data.redis.host=<redis-host>
spring.data.redis.port=<redis-port>
spring.data.redis.password=
spring.kafka.bootstrap-servers=<kafka-bootstrap-servers>
group-id=<kafka-consumer-group>
chat.kafka.batch.max-records=100
chat.kafka.batch.fetch-max-wait-ms=1000

# authentication
security.jwt.secret=<at-least-32-byte-secret>
security.jwt.issuer=<issuer>
security.jwt.access-token-minutes=<minutes>
security.jwt.refresh-token-days=<days>
security.jwt.secure-cookie=true

# mail / S3
naver.id=<mail-account>
naver.password=<mail-application-password>
cloud.aws.region.static=<aws-region>
cloud.aws.s3.bucketName=<image-bucket>

# WebRTC ICE
webrtc.ice.stun-url=<stun-url>
webrtc.ice.turn-urls=<comma-separated-turn-urls>
webrtc.ice.turn-shared-secret=<same-value-as-coturn>
webrtc.ice.turn-credential-ttl-seconds=<seconds>
```

앱 컨테이너에는 Compose가 DB 접속 정보, Redis 호스트·포트와 `SPRING_KAFKA_BOOTSTRAP_SERVERS`, `WEBRTC_TURN_URLS`, `TURN_SHARED_SECRET`을 전달합니다. 호스트에서 JAR를 실행하면 이 값들을 별도로 설정합니다. 이전 `bootstrap-servers` 설정은 `spring.kafka.bootstrap-servers`를 지정하지 않은 환경에서 계속 사용할 수 있습니다.

채팅 파일의 기본 경로는 서버 사용자 홈의 `.study/chat-files`입니다. 컨테이너를 교체해도 첨부 파일을 유지하려면 `chat.files.root`를 지정하고 해당 디렉터리에 영구 볼륨을 연결합니다. [채팅 파일 저장소와 프록시 준비](docs/chat-clients.md#배포)

WebSocket은 기본적으로 동일 출처에서 연결합니다. 외부 웹 출처를 허용해야 하면 `chat.websocket.allowed-origins`에 HTTPS 주소를 쉼표로 구분해 지정합니다.

AWS SDK 2.x는 이미지 버킷 `cloud.aws.s3.bucketName`과 리전 `cloud.aws.region.static`을 사용합니다. 운영 Compose에서는 `STUDY_S3_INSTANCE_PROFILE_ONLY=true`로 EC2 IAM 역할만 사용합니다. 역할 전용 모드가 꺼져 있으면 AWS 기본 자격 증명 체인을 먼저 확인합니다. SDK가 자격 증명을 찾지 못한 경우에만 기존 외부 설정의 `cloud.aws.credentials.accessKey`와 `cloud.aws.credentials.secretKey`를 함께 사용합니다. S3가 접근을 거부하면 다른 키로 재시도하지 않습니다. [운영 배포 전 S3 점검](docs/security-hardening.md#배포-순서)

Google/Naver OAuth2는 활성 프로필의 `spring.security.oauth2.client` 설정을 사용하고 메일에는 `naver.id`와 `naver.password`가 필요합니다. HTTPS 운영에서는 `security.jwt.secure-cookie=true`를 사용합니다. HTTP 로컬 개발에서는 해당 값을 `false`로 설정할 수 있습니다.

가입 메일의 반송을 확인하려면 발신 계정에서 POP3/SMTP를 사용하도록 설정하고 `naver.password`에 애플리케이션 비밀번호를 넣습니다. 가입 인증은 `pop.naver.com:995`에 TLS로 연결해 받은편지함을 읽습니다. [네이버 POP3/SMTP 설정](https://help.naver.com/service/30029/contents/21340?osType=PC)

Compose의 새 Redis 볼륨은 메모 자동 저장에 필요한 AOF와 `noeviction`을 활성화합니다. 기존 RDB 볼륨과 JAR에서 사용하는 별도 Redis의 전환 방법은 메모 운영 문서에 정리했습니다. [메모용 Redis 설정](docs/memo-service.md#운영-redis-설정--배포-전-확인)

### 로컬 JAR 실행

```bash
./gradlew clean build
SPRING_CONFIG_ADDITIONAL_LOCATION=file:/path/to/study-config/ \
  java -jar build/libs/study-0.0.1-SNAPSHOT.jar
```

실행 JAR만 만들 때는 `./gradlew bootJar`를 사용합니다. 기본 테스트는 별도로 실행합니다.

Windows PowerShell에서는 `./gradlew` 대신 `.\gradlew.bat`를 사용할 수 있습니다.

## 배포 전 확인

### 화면과 API 버전

Gradle은 빌드 시점의 밀리초 값을 화면과 서버가 공유하는 버전 번호로 기록합니다. 같은 JAR을 재시작해도 번호가 유지됩니다. 한 배포에 여러 이미지를 별도로 빌드한다면 모든 빌드에 동일한 `STUDY_RELEASE_VERSION`을 지정하세요. 이전 배포보다 큰 1~15자리 양의 정수를 사용합니다. Docker 빌드에서는 `--build-arg STUDY_RELEASE_VERSION=...`으로 전달합니다.

웹 화면은 같은 출처의 fetch와 XHR에 `X-Study-Client-Version`을 보냅니다. 서버는 `X-Study-Version`으로 현재 버전을 알리고, 화면 버전이 낮을 때만 `X-Study-Refresh: 1`을 추가합니다. 버전 헤더를 보내지 않는 기존 클라이언트도 원래 응답을 받습니다. 모바일 앱 자체 버전과는 별개입니다.

새 버전이 확인되면 현재 화면에 한 번 안내합니다. 사용자가 직접 새로고침할 때까지 입력 내용과 진행 중인 작업을 유지합니다. 복원된 화면이나 API 호출이 없는 화면은 정적 스크립트에 `HEAD` 요청을 보내 버전을 확인합니다. 백그라운드 탭에서는 주기적인 확인을 중지합니다.

### MySQL 스키마 변경

운영 DB는 **백업과 복원본 검증 → 쓰기 중지 → 마이그레이션 및 검증 → 새 버전 기동** 순서로 전환합니다. Flyway 작업은 서버 시작과 분리되어 있습니다. [버전별 SQL](src/main/resources/db/mysql)은 기존 테이블을 변경하는 용도이며 빈 스키마를 만드는 전체 DDL은 포함하지 않습니다.

1. 배포 환경에 `STUDY_MIGRATION_URL`, `STUDY_MIGRATION_USER`, `STUDY_MIGRATION_PASSWORD`를 주입하고 `./gradlew migrationInfo`로 이력을 확인합니다.
2. 처음 Flyway로 전환하는 기존 DB만 [기준선 확인 절차](docs/schema-migrations.md#처음-전환할-때)를 따릅니다. 실제로 적용한 마지막 버전을 확인한 뒤 `STUDY_BASELINE_VERSION`을 지정해 `./gradlew migrationBaseline`을 한 번 실행합니다. 기준선까지의 SQL은 실행되지 않습니다.
3. `./gradlew migrateDatabase validateMigrations`로 미적용 마이그레이션을 실행하고 적용 이력과 체크섬을 검증합니다. 운영 기동 시 Hibernate `validate`로 엔티티 매핑도 확인합니다.

이 단계에서 [종료된 기능의 테이블 정리](docs/schema-migrations.md#종료된-기능의-테이블-정리)가 버전별로 한 번 실행됩니다. **구조와 의존성 검사를 통과한 테이블은 데이터까지 삭제됩니다.** `V20270101_01`이 이미 적용된 환경에서도 `V20270101_02`가 구형 도서·점수 테이블 3개와 JDBC 세션 테이블 2개를 확인합니다. 배포 전 백업과 다른 앱의 세션 저장소 사용 여부를 확인하고 배포 로그에서 `V20270101_02`의 결과를 확인합니다. JAR 교체나 Compose 재시작만으로는 실행되지 않습니다.

| 기존 서버의 변경 범위 | 확인할 내용 |
| --- | --- |
| 채팅·계좌·게시글 | [중복 데이터 점검](docs/schema-migrations.md#20261217_01-배포-전-점검), [채팅방 권한과 임시 첨부 SQL](src/main/resources/db/mysql/V20261123_01__chat_access_and_image_upload.sql), [채팅 클라이언트](docs/chat-clients.md#배포), [게시글 결제](docs/schema-migrations.md#20261221_01-유료-게시글), [독후감 기능 종료](docs/schema-migrations.md#20261222_02-독후감-기능-종료) |
| 작업실·템플릿 | [프로젝트, 활동, 판매 버전, 환불, 챌린지](docs/member-studio.md#배포와-검증) |
| 관리자 인증·할 일 | [복구 코드와 인증 앱, 보안 메일](docs/security-hardening.md#배포-순서), [할 일 시작일](src/main/resources/db/mysql/V20261225_04__todo_start_date.sql) |
| Kafka 활동 분석 | [활동 이력·검색어 색인 및 DLT 유일 인덱스 변경](src/main/resources/db/mysql/V20261228_01__activity_stream.sql) |

### Kafka 활동 분석과 푸시 전환

**활동 outbox를 처리할 수 없는 구버전과 새 버전을 함께 운영하지 않습니다.** `V20261228_01`은 기존 실패 이력의 유일 인덱스도 변경하므로 Hibernate 자동 DDL에만 맡기지 않습니다.

1. 토픽을 직접 관리한다면 `topic`, `topic2`, `topic.DLT`, `topic2.DLT` 외에 `topic2.push.DLT`, `study.activity.v1`, `study.activity.v1.DLT`를 준비합니다.
2. 새 버전 기동 후 `/admin/kafka#activity`에서 소비 지연과 실패를 확인합니다. `{group-id}.push`는 기기 푸시를, `{group-id}.activity-v1`은 활동 분석을 맡습니다. `spring.study.scheduling.enabled=false`에서는 활동 분석용 Kafka Streams가 시작되지 않습니다.
3. 처음 전환할 때 **활동 복구 및 검색어 재생성**을 실행해 기존 공개 게시글을 색인합니다. 이력이 없는 과거 활동은 추정해서 채우지 않습니다. [Kafka 배포와 재처리](docs/kafka-operations.md#활동-분석-배포)

### 운영 Compose와 ALB

[운영용 덮어쓰기](docker-compose.production.yml)는 Hibernate 검증과 EC2 IAM 역할 전용 S3 설정을 적용합니다. DB 검증과 IAM 역할, 인증 앱 키, 접속 경로 설정을 확인한 뒤 실행합니다.

```bash
GIT_COMMIT=$(git rev-parse HEAD) docker compose -f docker-compose.yml -f docker-compose.production.yml up -d --build app
```

ALB를 사용하는 경우 **상태 검사 허용**과 **전달된 클라이언트 IP 신뢰**는 별도 설정입니다.

1. 앱 포트의 접근 출처를 ALB 전용 보안 그룹으로 제한하고 `server.forward-headers-strategy=none`을 유지합니다. `security.ip-block.alb-health-sources`에 실제 ALB가 사용하는 모든 서브넷의 CIDR을 지정합니다.
2. 대상 그룹의 상태 검사 경로를 `/internal/health/alb`, 성공 코드를 `200`으로 변경하고 대상 탭에서 모든 대상이 **Healthy**인지 확인합니다.
3. ALB의 전달 방식을 확인한 뒤 `security.ip-block.trusted-proxies`에 신뢰할 프록시 대역을 등록합니다. `/admin/ip-blocks`의 **현재 접속 경로**에서 Wi-Fi와 LTE 요청을 각각 확인합니다. 정상 경로 검증을 마친 후에만 프록시 전용 모드를 검토합니다.

직접 접속 환경에서는 신뢰 프록시 목록을 비워 둡니다. 예시 주소, 서버 공인 IP, 관측한 ALB IP 한 개를 복사해 사용하지 않습니다. [ALB 구성과 환경 변수 대응표](docs/access-protection.md#aws-alb-적용-순서)

## TURN 배포 설정

STUN만으로는 대칭 NAT, 회사/통신사 방화벽 등 일부 네트워크에서 직접 연결할 수 없습니다. 서로 다른 네트워크 간 통화를 안정적으로 제공하려면 공인 IP가 있는 Coturn과 relay port가 필요합니다.

### AWS Security Group

| 유형 | Port | Source | 용도 |
| --- | --- | --- | --- |
| TCP | 3478 | `0.0.0.0/0` | TURN over TCP |
| UDP | 3478 | `0.0.0.0/0` | TURN/STUN 요청 |
| UDP | 49160-49200 | `0.0.0.0/0` | 음성·영상 미디어 중계 |

`49160-49200`은 **41개의 UDP port**를 하나의 port range rule로 여는 것입니다. Security Group rule을 41개 만들 필요는 없습니다. IPv6 클라이언트까지 직접 허용하려면 동일 rule에 `::/0`도 별도로 검토합니다.

`203.0.113.10` 같은 주소는 문서 예시용 TEST-NET IP이므로 실제 서버에서 동작하지 않습니다. 반드시 EC2 public/Elastic IP로 교체해야 합니다.

네트워크와 통화 설정도 함께 확인합니다.

- EC2 Security Group뿐 아니라 OS firewall과 Docker port mapping도 같은 범위를 허용해야 합니다.
- NAT 환경의 TURN 서버는 `external-ip`에 실제 public IP를 지정해야 합니다.
- `TURN_SHARED_SECRET`과 `webrtc.ice.turn-shared-secret` 값은 정확히 같아야 합니다.
- 운영 웹은 HTTPS, WebSocket은 WSS로 제공해야 브라우저가 마이크 사용을 허용합니다.
- 장기적으로 3478 TCP/UDP와 5349 TLS TURN을 함께 제공하면 제한적인 네트워크 대응 범위가 넓어집니다.

## 개발 전 검사

최초 한 번 `git config --local core.hooksPath .githooks`를 실행합니다. macOS·Linux에서는 훅에 실행 권한이 없으면 `chmod +x .githooks/pre-commit .githooks/pre-push`도 실행합니다. 로컬 커밋은 스테이징한 변경, 푸시와 CI는 새 커밋별 변경과 메시지·작성자 주소를 검사합니다. `node tools/secret-check.cjs worktree`는 무시되지 않은 새 파일도 확인합니다. 출력은 위치와 규칙명만 포함합니다. 바이너리 내부와 모든 개인정보를 탐지하지는 못하므로 검토를 병행하세요.

## 테스트

| 목적 | 명령 |
| --- | --- |
| 기본 Java·JavaScript 회귀 테스트 | `./gradlew test` |
| Java 테스트 한 종류만 | `./gradlew test --tests '*AccountMoneySafetyTest' -x jsTest` |
| JavaScript 전체 또는 단일 파일 | `./gradlew jsTest` 또는 `node --test src/test/js/account-moves.test.cjs` |
| 모바일 OpenAPI 호환성 | `python3 tools/check_mobile_contract.py` |
| 작업실 브라우저 테스트 | `node src/test/browser/workspace.cjs` (Chrome 필요) |
| MySQL 마이그레이션·Redis 재시작·Kafka 장애 복구 | `./gradlew infrastructureTest` (전용 MySQL과 `redis-server` 필요) |
| [채팅방 목록 동시 조회 비교](docs/testing.md#채팅방-목록-동시-조회) | `./gradlew workspaceBenchmark` |

`./gradlew build`에 기본 회귀 테스트가 포함되며 `./gradlew regressionTest`도 같은 테스트를 실행합니다. 인프라 테스트와 벤치마크는 별도 작업입니다. Node 경로는 `-PnodeExecutable=/절대경로/node`로 지정할 수 있습니다.

Java 결과는 `build/reports/tests/test/index.html`에서, JavaScript 결과는 콘솔에서 확인합니다. [분야별 검증 범위](docs/testing.md) · [통합 테스트 환경 설정](docs/testing.md#인프라-통합-테스트) · [CI 구성](.github/workflows/verify.yml)

## 주요 경로

### 화면

| 화면 | 경로 |
| --- | --- |
| 소개·읽기 전용 체험, 비로그인 게임 | `/`, `/alley`, `/sauna` |
| 로그인·회원가입·관리자 추가 인증 | `/member/login`, `/member/register`, `/member/login/verify` |
| 내 정보·로그인 기기 | `/member/detail`, `/member/devices` |
| 통합 검색 | `/search` · 기존 `/board/search`, `/member/search`도 해당 범위로 열립니다. |
| 피드·전체 게시글·글쓰기·구매한 글 | `/board/main`, `/board/all`, `/board/write`, `/board/purchases` |
| 내 작업실·프로젝트·템플릿·스토어 | `/studio`, `/studio#projects`, `/studio#templates`, `/studio#store` |
| 모임·챌린지·프로필 꾸미기 | `/studio#rooms`, `/studio#challenges`, `/studio#profile` |
| 보관함·소장본 | `/studio#folders`, `/collection` |
| 채팅 목록·채팅방과 통화 | `/chat/chatList`, `/chat/chatRoom?roomId={roomId}` |
| 알림·게시글 반응 | `/notification/list`, `/favorites` |
| 추천 영상·옥상 놀이터 | `/recommendation`, `/playground` |
| 내 기록 | `/memos`, `/diary/list`, `/diary/write`, `/todo/week`, `/studio?review=1#month` |
| 할 일 | `/todo`, `/todo#group`, `/todo#focus` |
| 계좌·이체·거래 내역·후원과 더치페이 | `/account`, `/account/transfer?email={email}`, `/account/transactions?account={account}`, `/account/payments` |
| 고객센터 | `/report/my`, `/report?targetType=FORBIDDEN_WORD`, `/bug-report`, `/appeal` |

### 관리자 화면

| 화면 | 경로 |
| --- | --- |
| 대시보드·운영 도구·서비스 점검 | `/admin/administrator`, `/admin/operations`, `/admin/service-review` |
| 로그인 보안·활성 세션·관리자 인증과 복구 | `/admin/login-security`, `/admin/login-sessions`, `/admin/recovery-codes` |
| 접속 경로·IP 및 이메일 차단·장애 이력 | `/admin/ip-blocks`, `/admin/system/incidents` |
| 신고·버그·금칙어·상소 | `/admin/report`, `/admin/report/bugs`, `/admin/forbidden/word/list`, `/admin/appeal` |
| 계좌 거래 흐름·추천 영상 설정 | `/admin/account/transactions`, `/admin/recommendation` |
| Kafka·활동 분석·Redis·이벤트 로그·파일 | `/admin/kafka`, `/admin/kafka#activity`, `/admin/redis`, `/admin/event-logs`, `/admin/files` |

### REST API

아래는 기능별 대표 경로입니다. 앱의 요청·응답 필드는 [모바일 OpenAPI](docs/mobile.openapi.json)에서 확인합니다.

| 기능 | 경로 |
| --- | --- |
| 모바일 기능 확인·인증·푸시 | `/api/mobile/capabilities`, `/api/mobile/auth/**`, `/api/mobile/push/**` |
| 회원·기기·비밀번호·메일 인증 | `/api/member/**`, `/api/member/devices`, `/api/mail/**` |
| 인기·추천·활동 | `/api/activity/posts`, `/api/activity/people`, `/api/activity/me`, `/api/activity/days` |
| 검색 제안·최근 기록 | `/api/activity/suggest`, `/api/activity/history` |
| 게시글·사진·동영상·댓글·대댓글 | `/api/board/**`, `/api/boardImg/**`, `/api/comment/**`, `/api/reply/**` |
| 게시글 반응·팔로우·컬렉션 | `/api/studio/reactions/board/{id}`, `/api/favorite/**`, `/api/follow/**`, `/api/collection/**` |
| 일기·메모·할 일 | `/api/diary/**`, `/api/memos/**`, `/api/todo/**` |
| 작업실·모임·챌린지 | `/api/studio/**`, `/api/organizer/**`, `/api/studio/challenges/**` |
| 프로젝트·칸반·템플릿 거래 | `/api/studio/projects/**`, `/api/studio/templates/**` |
| 채팅방·메시지·투표·통화 | `/api/chat/**`, `/api/chat/client/calls` |
| 변경 이력·누락 복구·저장 확인 | `/api/chat/sync`, `/api/chat/missed`, `/api/chat/message/{id}/receipt` |
| 채팅 첨부 파일 | `/api/chat/rooms/{room}/files`, `/api/chat/rooms/{room}/files/{id}` |
| 알림·SSE | `/api/notification/**` |
| 신고·금칙어 신청·버그·상소 | `/api/report/**`, `/api/bug-reports`, `/api/appeal/**` |
| 계좌·유료 글·후원·정산 | `/api/account/**`, `/api/board/purchase`, `/api/payments/**` |
| 관리자·시스템 상태·장애·통화 종료 | `/api/admin/**`, `/api/studio/admin/ops` |
| 활동 분석·복구·Redis 기능 지표 | `/api/admin/kafka/activity`, `/api/admin/kafka/activity/replay`, `/api/admin/redis/features` |

### 회원가입과 비밀번호 확인

이메일 회원가입은 `/member/register/verify`에서 가입용 번호를 확인한 뒤 `/member/register`에서 완료합니다. 인증번호와 가입 권한은 각각 5분 동안 유효하고, 가입 권한은 인증한 브라우저 세션에서 한 번 사용할 수 있습니다. 번호를 확인할 때와 가입을 제출할 때 발송 메일의 `Message-ID`와 수신 주소가 모두 일치하는 영구 반송을 확인합니다. 영구 반송이 확인되면 해당 주소로의 인증 메일 발송을 24시간 중지합니다. 받은편지함 조회에 실패하면 재시도할 수 있는 오류를 반환합니다.

비밀번호 찾기는 `POST /api/mail/confirm`에서 번호를 발송하고 `POST /api/mail/verify`에서 번호를 확인해 일회용 `verificationToken`을 받습니다. 인증번호와 토큰은 각각 5분 동안 유효하며 메일 재발송 간격은 1분입니다. 비밀번호 찾기와 비로그인 상소는 번호를 요청한 브라우저 세션에서 인증번호를 확인합니다.

회원가입, 비밀번호 찾기·변경, 비로그인 상소에서 같은 인증번호를 5회 틀리면 그 번호가 만료되고 해당 주소의 같은 용도 인증을 5분간 제한합니다. 24시간 안에 반복하면 15분, 이후에는 최대 60분까지 늘어납니다. SMTP에서 수신 주소를 거절하거나 가입 메일의 영구 반송을 확인하면 해당 주소로의 인증 메일 발송을 24시간 중지합니다. 관리자가 등록한 영구 차단과 기존 차단 기록은 유지합니다. MySQL 스키마를 수동 관리한다면 배포 전에 [이메일 인증 차단 SQL](src/main/resources/db/mysql/V20261126_01__email_verification_attempts.sql)을 적용합니다.

로그인한 회원의 비밀번호 변경은 인증번호를 요청한 로그인 세션에서만 완료할 수 있습니다. 인증 후 10분 이내에 한 번만 사용할 수 있습니다. 관리자 인증 앱 등록과 복구 코드 발급 방법은 [보안 변경과 배포 점검](docs/security-hardening.md)을 참고하세요.

관리자 메인의 **IP·이메일 영구 차단** 화면에서 이메일 주소와 차단 시각을 확인할 수 있습니다. 해시만 저장된 이전 기록은 주소 미기록으로 표시되며, 같은 주소의 발급 요청이 다시 들어오면 차단 기록에 주소가 채워집니다. MySQL 스키마를 수동 관리한다면 기존 이메일 인증 차단 SQL에 이어 [이메일 주소 표시 SQL](src/main/resources/db/mysql/V20261127_01__blocked_email_address.sql)을 적용합니다.

### WebSocket 및 SSE

| 용도 | 경로 |
| --- | --- |
| 채팅 SockJS/STOMP 연결 | `/ws/chat` |
| 메시지 전송·방 구독 | `/api/chat/message/send`, `/sub/chat/room/{roomId}` |
| 기기 간 개인 이벤트 구독 | `/user/queue/chat-events` |
| 통화 시그널 전송·수신 | `/api/audio/signal`, `/user/queue/audio-call` |
| 옥상 WebSocket 연결 | `/ws/playground` |
| 실시간 알림 SSE | `/api/notification/stream` |

## 운영 및 장애 대응

모바일 푸시 설정, 로그인 기기 관리에 필요한 DB 변경, 별도 MySQL에서의 복원 검증은 [배포 및 복원 안내](docs/mobile-features-and-recovery.md)를 참고하세요.

- **로그인 보안**에서 현재 시간대와 직전 23시간의 비밀번호 실패, 잠금, IP 제한과 프록시 경로를 확인합니다. 활성 로그인에는 세션 발급 당시 IP가 남을 수 있습니다. 현재 요청의 경로는 `/admin/ip-blocks`에서 확인합니다.
- **Kafka 운영**에서 토픽별 소비 지연과 실패 이력을 조회합니다. 활동 탭에서 활성 회원·재방문·채팅 활동과 검토가 필요한 신고·거래를 확인하고 필요할 때 검색어와 활동을 복구합니다. [Kafka 운영 문서](docs/kafka-operations.md)
- 관리 메뉴의 **Redis 운영**에서 서비스와 메모 초안의 Redis 연결을 선택해 메모리, 처리량, 저장 상태를 확인할 수 있습니다. [Redis 운영 문서](docs/redis-operations.md)
- Kafka·Redis의 발행·수신 결과와 재시도는 최근 7일간 조회할 수 있습니다. [이벤트 로그 운영 문서](docs/integration-event-logs.md)
- 관리자 비공개 S3 버킷은 [관리자 파일 스토리지](docs/admin-file-storage.md)의 설정을 사용합니다.

### 관리자 파일 보관함

관리자 파일 보관함 `/admin/files`에서 파일을 업로드하고 목록 조회·다운로드할 수 있습니다. 실행 파일(`.exe`), 압축 파일, HTML, 확장자 없는 파일 등 형식을 제한하지 않습니다. 기존 게시글·채팅 이미지 업로드 제한은 변경하지 않습니다.

- 화면과 `/api/admin/files/**` API는 모두 `ADMIN` 권한이 필요합니다. 파일 URL을 알아도 비로그인 사용자나 일반 회원은 내려받을 수 없습니다.
- 업로드 전 `GET /api/admin/files/csrf`로 받은 `headerName`/`token`을 요청 헤더에 넣고, `POST /api/admin/files`의 multipart `file` 필드로 전송합니다. 페이지에서 자동 처리하며, API 직접 호출 시에도 CSRF 쿠키와 헤더가 필요합니다.
- 실제 파일은 **별도 비공개 S3 버킷**의 `admin-files/<UUID>`에 저장합니다. 같은 원본 파일명을 다시 업로드하면 기존 UUID와 DB 행을 재사용하며, S3 Versioning으로 이전 버전을 보존합니다. DB에는 ID·원본 파일명·크기·업로더 ID·최초 생성 시각과 정상 저장된 `s3_version_id`를 저장하고, 다운로드는 이 버전을 지정합니다. 기존 이미지용 `cloud.aws.s3.bucketName`과 업로드 기능은 그대로 유지합니다.
- 업로드에는 S3 버전 관리 `Enabled` 상태가 필요합니다. 실패 시 객체 키 전체를 삭제하지 않고 이번 업로드의 버전만 정리합니다. 서버 IAM에 `s3:GetBucketVersioning`, `s3:GetObjectVersion`, `s3:DeleteObjectVersion` 권한을 추가해야 합니다. 버킷 설정이나 IAM은 애플리케이션이 변경하지 않습니다.
- S3 공개 URL이나 presigned URL을 클라이언트에 제공하지 않습니다. 서버가 관리자 권한을 확인한 뒤 S3 스트림을 `attachment`/`application/octet-stream`으로 전달합니다. 실행·압축 해제·악성코드 검사는 하지 않습니다.
- 관리자 S3 버킷 설정이 없거나 버킷의 퍼블릭 액세스 차단 4개 항목을 확인할 수 없으면 업로드/다운로드를 거부합니다. 공개 이미지 버킷이나 로컬 디스크로 대체 저장하지 않습니다. 버킷·IAM 권한을 자동 생성하거나 변경하지 않습니다.
- 프로젝트 내부 영구 파일 저장과 전용 Docker 파일 볼륨은 사용하지 않습니다. 요청 처리 중에는 서블릿 컨테이너의 multipart 임시 파일이 사용될 수 있습니다. DB와 S3 데이터를 함께 보존하세요.
- 게시글 동영상, 사진과 관리자 파일은 Spring의 multipart 공통 설정으로 **파일당 100MB, 요청 전체 1GB**를 적용합니다. 관리자 화면도 공통 파일당 상한을 표시하며 별도 관리자 용량 설정은 사용하지 않습니다. 요청 전체 상한에는 multipart 부가 데이터도 포함됩니다. 한 요청에 첨부할 수 있는 게시글 파일은 총 10개입니다. Nginx 사용 시 업로드 경로의 `client_max_body_size`도 확인하세요. 무제한 용량 설정은 지원하지 않습니다.

Docker Compose 실행 전 `.env`에 실제 생성한 관리자 전용 버킷 이름을 넣습니다.

```dotenv
ADMIN_FILES_S3_BUCKET=your-private-admin-file-bucket
```

직접 JAR/IDE로 실행할 때는 같은 환경 변수 또는 배포용 `application.properties`를 사용합니다.

```properties
admin.files.s3.bucket=your-private-admin-file-bucket
# multipart 파일과 요청 상한, 요청 크기에는 부가 데이터 포함
spring.servlet.multipart.max-file-size=100MB
spring.servlet.multipart.max-request-size=1GB
```

버킷 준비, IAM 정책 예시, 오류별 확인 사항과 DB 변경은 [관리자 파일 S3 배포 안내](docs/admin-file-storage.md)를 확인하세요. `s3_version_id VARCHAR(1024) NULL` 컬럼이 필요하며 기존 컬럼이 있다면 삭제하지 마세요. `ddl-auto=update`를 사용하지 않는 환경은 배포 전에 문서의 DDL을 적용해야 합니다. 기존 S3/로컬 파일이나 같은 이름의 중복 DB 행을 자동 삭제·병합하지 않습니다.

### 관리자 운영 도구

**관리자 → 대시보드**(`/admin/administrator`)의 **조치 필요**에서 미확인 장애와 접수 대기 신고를 각각 최신 5건까지 확인하고 해당 항목으로 바로 이동할 수 있습니다. 현재 로그인 일시 잠금과 직전 실행이 실패한 예약 작업도 이곳에 표시합니다. 현재 접속자 수는 **서버 성능 → 현재 접속**에서 확인합니다.

**관리자 → 운영 도구**(`/admin/operations`)에서 미확인 장애, 최근 1분의 API 5xx, 직전 실행이 실패한 예약 작업을 확인합니다. 처음 서버를 시작했거나 경보 점검이 1분 넘게 지연되면 이를 별도로 표시합니다.

| 확인하려는 내용 | 메뉴 | 할 수 있는 일 |
| --- | --- | --- |
| 예약한 글이나 알림이 지연됨 | 대기·오류 | 유형과 상태로 좁혀 한 건씩 재시도하고 반복 장애 확인 |
| 일괄 작업 일부가 실패함 | 예약 작업 | 작업명과 상태로 검색하고 최근 오류 확인 |
| 오류 신고에 요청 ID가 있음 | 요청 추적 | 단계별 결과와 소요 시간, 실패·재시도 횟수 확인 |
| API 응답이 느리거나 제한됨 | 성능·배포 | 경로 검색, 5xx·429 필터, p95·p99 정렬, DB 연결 대기 확인 |
| 이용량이 달라진 시점이 궁금함 | 이용 통계 | 최근 7일의 일별 가입·게시글·댓글·채팅 활동과 최근 24시간의 시간대별 최대 동시 접속자 확인 |
| 관리자가 설정을 바꾼 시점이 궁금함 | 관리 이력 | 기간·관리자 ID·HTTP 결과·요청 경로별 검색 |

기능 중지와 점검 예약은 **운영 현황**에서 관리합니다. [운영 도구 사용법과 집계 범위](docs/member-studio.md#관리자-운영-현황)를 참고하세요.

### 관리자 시스템 상태

관리자 대시보드의 **서버 성능**에서 CPU, 메모리, 디스크, JVM 힙, Redis를 선택하면 해당 리소스의 그래프와 상세 수치를 확인할 수 있습니다. 그래프 위에 포인터를 올리거나 터치하면 해당 시점의 측정값이 표시됩니다. 디스크는 서버 루트 볼륨의 저장 공간 사용률을 표시하며 80%부터 경고합니다.

- **CPU → 프로세스별 CPU 보기**에서 PID, 실행 파일 이름, CPU 사용률, 메모리 사용량을 확인합니다. CPU 또는 메모리 기준 상위 100개를 표시하며 메모리·JVM 탭에서 열면 메모리순으로 시작합니다.
- 목록을 보는 동안 약 3초마다 갱신합니다. CPU 사용률은 두 측정 사이에 사용한 CPU 시간을 경과 시간과 가용 CPU 수로 나눈 값입니다. 예를 들어 4코어 중 한 코어를 계속 사용하면 25%입니다. 첫 측정이나 긴 중단 뒤에는 다음 측정부터 표시하고, 새 프로세스나 측정할 수 없는 값은 `—`로 표시합니다.
- 관리자 전용 `GET /api/admin/system/processes?sort=cpu`는 현재 앱 인스턴스에서 볼 수 있는 프로세스만 반환합니다. 컨테이너에서는 호스트의 전체 목록과 다를 수 있습니다. 정렬 기준을 생략하면 `memory`입니다. 실행 인자와 전체 경로는 제공하지 않습니다.
- CPU, 메모리, 디스크, JVM 힙은 최근 60초(1초 간격)와 최근 30분(30초 구간별 마지막 측정값)을 전환할 수 있습니다. Redis는 기존 30초 주기의 최근 30분 기록을 사용합니다. 측정 이력은 서버 인스턴스 메모리에 보관하므로 재시작하면 초기화됩니다.
- 전체 상태는 30초마다 조회합니다. 최근 60초를 볼 때는 관리자 전용 `GET /api/admin/system/performance?since={sampledAt}`으로 새 측정값만 받습니다. 이전 시각이 이력에 없으면 최근 60초 전체를 받습니다. 일시 정지하거나 다른 브라우저 탭으로 이동하면 화면의 자동 조회가 중지됩니다.

`GET /api/admin/system/status`는 다음 항목을 제공합니다.

- 시스템/process CPU
- 시스템 메모리·캐시·스왑, JVM 힙 사용/확보/최대, 비힙, 누적 GC 횟수와 시간
- Linux에서 JVM과 호스트의 총 메모리가 일치하면 사용량은 `MemTotal - MemAvailable`입니다. 컨테이너 한도가 다르거나 가용량을 읽지 못하면 JVM의 운영체제 지표를 사용합니다. 캐시는 별도 참고값이며 사용량에서 다시 빼지 않습니다.
- 기본 Redis 인스턴스의 사용량·RSS는 30초 간격으로 수집합니다. INFO 권한이나 연결이 없으면 측정 불가로 표시합니다.
- disk 사용량과 JVM uptime
- 온라인 session과 활성 채팅방 접속 수
- Kafka outbox 대기·실패 수와 옥상 경기 저장 대기 수. 경기 저장 실패 시 해당 참가자의 순서를 유지하면서 최대 5분 간격으로 재시도합니다.
- 서버 시작 시각과 JAR 빌드 시 기록한 Git 커밋. Git 정보가 있는 체크아웃에서 `bootJar`를 실행하면 미커밋 변경 여부도 기록합니다. Docker 빌드는 `.git`을 제외하므로 빌드 인수 `GIT_COMMIT`으로 전달한 커밋을 기록합니다. 인수를 생략하면 커밋 값은 비어 있습니다.

**조치 필요**는 화면을 열거나 새로고침할 때 `GET /api/admin/dashboard`로 조회합니다. 신고자 정보와 신고 본문은 상세 화면에서만 조회합니다. 장애 경로는 등록된 경로 패턴으로 표시하며 매칭되지 않으면 **미등록 경로**로 표시합니다. 이용 통계는 `/admin/operations#usage`를 열 때 별도로 조회합니다.

### 서버 장애 기록

애플리케이션의 내장 Tomcat이 완료한 HTTP 4xx·5xx 응답을 `system_incident`에 저장합니다. 알림 스트림의 응답 연결이 끊기면서 발생한 500 오류는 장애 기록에서 제외합니다.

- 발생 시각, HTTP method, 쿼리 문자열을 제외한 요청 경로와 최종 상태 코드
- IP 차단 설정과 같은 신뢰 프록시 기준으로 확인한 요청 IP
- 예외 유형, 4xx 상태 설명, 서버 예외 메시지
- 상태 코드를 포함한 정보가 일치하는 미확인 장애의 반복 발생 횟수
- 관리자 확인 여부와 확인 시각

4xx 응답에는 접속 경로, 서버가 확인한 회원·관리자 세션 여부, 업무 오류나 일시 제한 사유를 함께 표시합니다. 장애 기록은 IP 영구 차단을 실행하거나 로그인 실패를 다시 집계하지 않습니다.

관리자 하단의 **장애 로그** 탭(`/admin/system/incidents`)에서 미확인 기록이나 상태 코드별 이력을 조회하고 개별·전체 확인 처리를 할 수 있습니다. 대시보드의 **미확인 장애**를 누르면 미확인 필터가 적용됩니다. 최근 미확인 기록 최대 30건은 `GET /api/admin/system/incidents`, 개별 확인은 `PATCH /api/admin/system/incidents/{id}/acknowledge`에서 제공합니다.

관리자 웹 장애 로그는 목록과 상세 화면에 기록된 IP 전체를 표시합니다. 보존 기간(`security.incident.ip-retention-days`, 기본 30일)이 지나 삭제된 주소는 **미기록**으로 표시합니다. 미확인 장애 목록 API와 모바일 응답에서는 IP 일부를 가리고, 활성 로그인에서는 이메일과 IP 일부를 가립니다.

장애 로그는 페이지당 30건을 표시합니다. 페이지를 열면 Redis에서 지역을 한 번에 읽어 저장된 지역과 내부 네트워크를 바로 표시합니다. 캐시에 없는 공인 IP는 관리자가 **지역 조회**를 누르면 외부 서비스(기본 IPinfo)에 원본 IP를 보내 대략적인 접속 지역을 확인합니다. 같은 페이지에서 IP가 같은 기록은 결과를 함께 표시합니다. 성공한 결과는 7일간 캐시하고, 조회 제한(429)에 걸리면 `Retry-After`에 따라 외부 조회를 잠시 멈춥니다. IPinfo 인증에는 `IPINFO_TOKEN`을 사용합니다.

기본으로 관리자 수동 조회만 켜져 있습니다. `ip-location.external-enabled`를 명시하면 수동 조회와 차단된 접속의 자동 조회에 모두 적용합니다. 수동 조회는 `ip-location.incident-lookup-enabled`(`IP_LOCATION_INCIDENT_LOOKUP_ENABLED`) 설정이 우선합니다. 기존에 외부 조회를 꺼 둔 환경에서 관리자 조회만 허용하려면 `IP_LOCATION_INCIDENT_LOOKUP_ENABLED=true`를 설정합니다.

`ddl-auto=update`를 사용하면 기존 `system_incident`에 미확인 기록의 중복 생성을 막는 `open_key` 컬럼과 관련 인덱스가 추가됩니다.

### 운영 보안

- 운영 `security.jwt.secret`은 최소 32바이트 난수로 설정합니다.
- HTTPS 환경에서는 `security.jwt.secure-cookie=true`를 유지합니다.
- OAuth, AWS, database, mail, JWT, TURN secret을 source code나 README에 기록하지 않습니다.
- 운영 스키마는 [Flyway 배포 절차](docs/schema-migrations.md)를 거친 후 Hibernate `validate` 모드로 확인합니다.
- 만료된 Refresh Token과 비활성 회원 token은 scheduler가 정리합니다.
