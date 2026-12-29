# 웹과 공통 앱 기능 차이 58건 반영 결과

2026년 12월 29일 · 서버 및 웹 study · Android·iOS·Windows 공통 앱 KwanwooApp

[비교 당시 차이 목록](recheck-findings.csv)의 우선 14건과 후속 44건을 두 저장소에서 다시 대조했다. 아래 표는 항목별로 변경한 동작과 확인할 구현 위치를 가리킨다. 기준은 양쪽의 미커밋 변경을 포함한 소스다. 계정별 운영 동작이나 실기기 간 결과가 모두 같다는 보증까지 포함하지 않는다.

## 적용 순서와 확인 범위

- 서버와 웹을 먼저 배포하고 앱을 업데이트한다. 새 이체 결과 조회는 `POST /api/account/tran/receipt`를 사용한다. 구버전 서버가 조회를 지원하지 않으면 거래 내역을 확인하도록 안내하고 이체 요청을 보내지 않는다. 신고 원문 삭제는 서버의 지원 여부를 확인한다.
- [서버 경로와 클라이언트 호출 단서](routes-final.csv)를 81개 매핑 파일에서 다시 추출했다. 중복을 합치면 HTTP 메서드·경로 조합 512개와 STOMP 목적지 2개다. 이전 표에서 이체 결과 조회가 추가됐다. 분기와 중복을 유지하면 527행이다.
- 모바일 OpenAPI의 236개 조합이 모두 서버에 있고 두 저장소의 명세가 일치한다. 경로 표의 문자열 검색 대상은 웹 244개, 공통 앱과 플랫폼 진입부 282개, 별도 macOS 채팅 앱 47개 파일이다. ‘후보’는 경로 접두사 일부를 제외한 일치다. 빈칸은 동적 경로 등도 포함하므로 기능 누락으로 단정할 수 없다.
- 서버의 관리자·채팅 기기·모바일 계약 테스트와 H2에서의 이체·신고 회귀 검사를 통과했다. 웹은 Node 단위 검사, 앱은 Android 호스트 단위 검사와 iOS 시뮬레이터 대상·JVM 공통 모듈 컴파일을 통과했다. 브라우저, 실기기, 운영 계정, 외부 영상 재생, 실제 송금은 사용하지 않았다.
- 기기 전용 기능과 [별도 SwiftUI macOS 채팅 앱의 차이](recheck.md#부록--별도-macos-채팅-앱)는 기존 집계와 같이 제외했다. macOS의 이어받기와 통화 품질 전송은 [우선 변경](priority-fixes.md)에 포함됐다.

## 항목별 동작

### 신고·채팅·통화·계좌·알림

| 번호 | 반영한 동작 | 주요 확인 위치 |
|---|---|---|
| R01 | 일반 신고의 원문 삭제와 결정은 함께 처리한다. 회원 신고에는 삭제를 숨기며 템플릿 버전이 맞지 않아 종료할 수 없어도 신고를 열어 둔다. | ReportApiFacade.java, AdminActions.kt |
| R02 | 다른 기기의 방 탈퇴를 수신하면 같은 방의 대화·통화를 닫고 목록과 오프라인 저장본을 정리한다. | ChatClient.kt, AppEffects.kt, ChatListState.kt |
| R03 | 방 상세에 머무는 동안에도 숨김·삭제를 반영하며 사진 미리보기에서도 제거한다. | ChatRoom.kt, ChatHistory.kt, RoomFeatures.kt |
| R04 | 알림을 통한 방 진입은 참여 중인 방으로 제한한다. 나간 방은 명시적으로 재가입해야 한다. | common.js, ChatViewFacade.java, AppState.kt |
| R05 | 같은 버전에서도 공유 메모의 대기·완료·충돌을 갱신하고 확인 중 입력을 유지한다. | MemoEditorState.kt, MemoEditor.kt |
| R06 | 듣기만 참여할 때도 다른 기기의 연결을 이어받기 전에 확인한다. | client-tools.js, ClientTools.kt |
| R07 | 통화 품질 수치를 먼저 표시하고 동의한 측정값만 전송한다. | audio-call.js, CallSession.kt, VoiceCall.kt |
| R08 | 잔액이 부족할 때 기존 미확인 요청 번호와 출금·수취 계좌, 금액이 일치하는 이체 결과만 조회한다. | moves.js, AccountApiFacade.java, PendingMoves.kt, AccountManagementApi.kt |
| R09 | 알림함의 ‘여기까지 읽음’이 해당 메시지까지의 방 읽음 위치와 알림 상태를 함께 갱신한다. | notification/list.js, ChatAlertActions.kt |
| R10 | 입금·이체 직전 계좌와 금액을 확인하고 별도 고액 인증은 유지한다. | account/page.js, AccountManagement.kt |
| R11 | 알림 배너를 닫아도 미확인 수를 줄이지 않는다. | common.js, AppOverlays.kt |
| R12 | 게시글·댓글·채팅방을 열지 못하면 읽음 요청을 보내지 않는다. 웹은 같은 탭에서 1분 이내에 도착한 일치 경로만 인정한다. 탭 저장소가 차단되면 미확인 상태를 유지한다. | common.js, comment/panel.js, chat.js, AppState.kt |
| R13 | 기기 설정을 확인할 때까지 메시지 배너와 자동 수신 통화 표시를 보류하고 실패한 설정은 다시 조회한다. | common.js, call-alerts.js, audio-call.js, AppNotifications.kt |
| R14 | 삭제된 댓글·답글은 안내를 표시하고 남아 있는 목록에서 계속 탐색할 수 있다. | comment/panel.js |
| R15 | 웹에서 연결 중에도 45초마다 채팅 변경 내역을 확인한다. | client-tools.js |
| R16 | 앱에서 삭제·숨김 이벤트를 현재 검색 결과에도 적용한다. | ChatRoom.kt, ChatSearch.kt |
| R17 | 서버가 명시한 방 유형을 우선한다. 이름이 이메일 두 개처럼 보여도 단체방의 초대를 유지한다. | RoomApi.kt, RoomFeatures.kt |
| R18 | 관리자 채팅 목록에도 방 만들기, 코드 입장, 기기 설정과 통화 이력을 제공한다. | chat-directory.html |
| R19 | 웹 보관함에서도 방 이름과 참여자로 검색할 수 있다. | organize.js, chat/list.js |
| R20 | 참여자 변경과 앱 복귀 때 상단 통화 버튼을 갱신한다. | ChatRoom.kt |
| R21 | 앱에서 계정 전체와 현재 방의 최근 통화 100건을 구분해 요청한다. | ClientTools.kt |
| R22 | 파일 전송 실패 후 같은 전송 화면에서 원본을 유지한 채 재시도하면 기존 ID와 서버의 수신 위치를 확인한다. 화면을 닫고 재선택하면 새 전송이다. | RoomFiles.kt, ClientTools.kt |
| R23 | 공개에 동의한 기기는 채팅 외 화면에서도 온라인 상태를 갱신한다. 참여자 상태는 30초마다 갱신한다. | devices.js, ChatDevices.java, ClientTools.kt |
| R24 | 채팅 신고에서 접근할 수 있는 원문을 편집 가능한 참고 내용에 채운다. 원문을 주소에 넣지 않고 먼저 작성한 내용도 보존한다. | message-view.js, report/form.js |
| R25 | 방에 옥상 초대장을 전송하기 전에 확인한다. | RoomPlan.kt |

### 게시글·검색·회의록·개인 기록·영상

| 번호 | 반영한 동작 | 주요 확인 위치 |
|---|---|---|
| R26 | 답글 대상은 입력칸 밖에 표시한다. 자동 호칭이 본문으로 저장되지 않는다. | comment/panel.js |
| R27 | 유료 글을 제출하기 전에 판매가, 정산 계좌 끝자리와 구매 전 소개를 확인한다. | board/write.js |
| R28 | 프로필에서 연 게시글의 후원에도 작성자와 게시글 번호를 함께 전달한다. | boardModal.js |
| R29 | 관리자가 타인의 게시글과 댓글을 상세 화면에서 신고할 수 있다. | BoardScreens.kt, comment/panel.js |
| R30 | 게시글 상세와 프로필 양쪽에서 여러 번 사진을 선택하고 개별 제외 후 추가한다. 실패하면 다시 시도할 수 있도록 선택을 유지한다. | board/editor.js, board-feed.html |
| R31 | 검색 기록 저장 중지와 전체 삭제 전 확인하며 취소하면 설정을 유지한다. | search/history.js |
| R32 | 웹에 계정·방·모임별 회의록과 변경 시각을 임시 보관한다. 복구 시 기존 버전과 충돌을 확인한다. 공유 저장이나 직접 폐기 전에는 해당 브라우저에 남을 수 있다. | studio/work.js |
| R33 | 앱 모임 카드에 해당 채팅방 바로가기를 제공한다. | Rooms.kt |
| R34 | 일기는 제목만으로도 저장할 수 있다. | diary/write.html, DiaryRequestDto.java |
| R35 | 저장되지 않은 글이나 사진 변경이 있으면 목록 이동과 이탈 전에 확인한다. | diary/write.js |
| R36 | 웹 개인 메모에서 기기 초안 보관을 선택하면 전송 실패 후 복구할 수 있다. 원본이 바뀌거나 사라지면 새 사본을 만든다. | memo/drafts.js, memo/memos.js |
| R37 | 링크의 지정 시각을 먼저 적용한다. 이어보기 조회가 실패하거나 늦어지면 재시도·처음부터 보기·현재 위치 유지 등 상황에 맞는 선택지를 제공한다. | studio/videos.js, RecommendationScreen.kt |
| R38 | 재생 중 경과 시간을 누적하고 일시 정지와 화면 종료 때도 저장을 시도한다. 강제 종료나 통신 단절 때 마지막 저장은 실패할 수 있다. | RecommendationScreen.kt, NativePlayer, video-durations.js |
| R39 | 장면 메모와 공유에 쓸 시각을 현재 재생 위치와 별도로 지정한다. | studio/videos.js |
| R40 | 방장 플레이어가 보고하는 위치와 재생 여부를 기준으로 상영회를 동기화한다. 임의의 초 단위 이동을 지원한다. | Cinema.kt, cinema.js |
| R41 | 초대받은 정원을 열면 방문 기록이 남는다고 안내하고 하루 한 번 등록한다. 방명록은 따로 갱신한다. | Club.kt, roof.js, RoofActions.java |
| R42 | 방장이 배틀 초대를 받거나 거절해도 상영을 유지한다. 수락 후 배틀이 시작되면 이동한다. | RoofRoom.kt |
| R43 | 일기 임시본을 지워도 편집 중인 제목과 본문을 유지한다. | EditorDraftStore.kt, DiaryScreen.kt |
| R44 | 소장본에는 사진만 필수다. 링크를 넣는 경우 HTTP(S) 주소를 검증한다. | collection/save.js, CollectionScreen.kt |
| R45 | 같은 편집 화면에서 일기·소장본 저장만 실패하면 성공한 사진 업로드를 재사용한다. | diary/write.js, collection/save.js |
| R46 | 색상 필터에서 새 메모를 시작하면 해당 색상을 기본으로 선택한다. 기존 메모와 복구본은 원래 색상을 유지한다. | Memos.kt, MemoEditorState.kt |
| R47 | 일기 편집 중 기존 사진과 새 사진을 눌러 전체 비율로 볼 수 있다. | diary/write.js, diary/write.html |

### 계좌·결제·관리·인증

| 번호 | 반영한 동작 | 주요 확인 위치 |
|---|---|---|
| R48 | 웹에서 계좌 이름을 바꾸거나 잔액이 0인 입출금·해지 계좌를 삭제할 수 있다. | account/page.js |
| R49 | 더치페이에 받은 합계와 납부 인원을 표시하고 미납·마감·퇴장을 구분한다. | Payments.kt |
| R50 | 후원 내역에 거래번호를 표시한다. | Payments.kt, PaymentApi.kt |
| R51 | 상소를 상태별로 조회하고 검토 중인 건도 승인·반려할 수 있다. | AdminScreen.kt, AdminActions.kt |
| R52 | 임시 정지 종료 시각을 분 단위로 지정한다. | report_process.html, reportProcess.js |
| R53 | Redis 기능별 캐시 및 Kafka 일반 활동 통계도 자동 갱신한다. | AdminScreen.kt |
| R54 | 관리자 IP 차단 화면에서 현재 접속 경로와 프록시 및 헤더 처리 결과를 보여 준다. | MobileAdminApiFacade.java, AdminActions.kt |
| R55 | 운영 점검이 1분 넘게 지연된 경우와 직전 작업 실패 수를 안내한다. | Operations.kt |
| R56 | 예약·대기 작업을 이름·상태·유형·실패 조건에 맞춰 필터링한다. | Diagnostics.kt |
| R57 | 서버가 제공하는 DB 표본 최대 72개와 유휴 연결·느린 쿼리 수를 표시한다. | Operations.kt |
| R58 | 가입·계정 찾기·비밀번호 변경의 인증번호 재발송 대기 시간을 반영한다. | member/resend.js |
