# 계좌 결제 적용 후보

> **구현 현황** · 1순위 작성자 후원과 2순위 모임 비용 정산을 구현했습니다. 화면 경로와 최종 운영 기준은 [사용 안내](../README.md#작성자-후원과-채팅방-더치페이)에 정리했습니다. 아래는 구현 전 검토 기록입니다.

2026-12-21 현재 저장소 기준으로 **작성자 후원**과 **모임 비용 정산**을 먼저 추천합니다. 후원은 기존 계좌 결제를 가장 적은 변경으로 확장할 수 있습니다. 모임 정산은 채팅방에서 참석자 확인, 비용 분담, 납부 확인까지 한 번에 처리할 수 있다는 장점이 있습니다.

우선순위는 기존 기능을 얼마나 활용할 수 있는지, 회원이 직접 처리하던 일을 얼마나 줄여 주는지를 기준으로 정했습니다. 실제 이용량과 매출 데이터는 분석에 포함하지 않았습니다.

## 현재 가능한 결제

- [계좌 입금](../src/main/java/spring/study/account/facade/AccountFacade.java#L77)은 회원이 금액을 입력하면 [내부 잔액을 늘립니다](../src/main/java/spring/study/account/service/AccountService.java#L193). 아래 제안은 모두 서비스 안의 잔액으로 이용하는 기능입니다. 실제 현금 매출이나 외부 계좌 출금은 범위에 포함하지 않았습니다.
- [유료 게시글](../src/main/java/spring/study/board/facade/BoardPaymentFacade.java#L42)은 한 번의 거래로 구매자 출금, 작성자 입금, 거래 기록, 읽기 권한과 알림을 처리합니다. [계좌 잠금과 결제](../src/main/java/spring/study/account/service/AccountService.java#L105)는 다른 회원 간 결제에도 쓸 수 있습니다.
- [현재 구매 기록](../src/main/java/spring/study/board/entity/BoardPurchase.java#L14)은 한 회원이 한 글에 한 번만 결제하는 구조입니다. 여러 번 보낼 수 있는 후원과 회차별로 걷는 회비에는 각각 다른 중복 방지 기준이 필요합니다.

## 후보별 비교

개발량은 상대적으로 추정했습니다. 기존 계좌 거래에 기록과 화면을 추가하면 **소**, 새 권한이나 여러 회원의 상태를 함께 처리하면 **중**, 기간 관리나 환불 절차까지 필요하면 **대**로 표시했습니다.

| 순위 | 회원이 할 수 있는 일 | 돈을 받는 사람 | 적용할 기존 기능 | 추가 개발과 결정 사항 | 개발량 |
|---|---|---|---|---|---|
| 1 | 무료 글이나 프로필에서 작성자 후원 | 작성자 | [게시글 상세](../src/main/resources/templates/board/view.html), [프로필](../src/main/resources/templates/member/detail.html) | 후원 수신 동의, 정산 계좌, 반복 후원과 재시도 구분 | 소 |
| 2 | 모임이 끝난 뒤 식비·대관료 나누기 | 먼저 비용을 낸 회원 | [모임과 참석 응답](../src/main/java/spring/study/studio/social/Meetings.java#L97), [채팅방 참여자](../src/main/java/spring/study/studio/social/RoomAccess.java#L60) | 실제 참석자 확정, 개인별 금액, 납부 상태, 요청 마감 | 중 |
| 3 | 독후감에서 심화 해설 구매 | 독후감 작성 관리자 | [독후감 목록·상세](../src/main/java/spring/study/bookreview/service/BookReviewService.java#L25) | 기존 본문은 유지하고 별도 해설을 판매. 현재 [목록 응답](../src/main/java/spring/study/bookreview/dto/BookReviewResponseDto.java)에 본문까지 포함되므로 미구매 응답에 해설을 넣지 않도록 분리 | 중 |
| 4 | 채팅에서 친구에게 유료 글 선물 | 글 작성자 | [게시글 공유](../src/main/java/spring/study/chat/facade/ChatSendFacade.java), [열람 정책](../src/main/java/spring/study/common/service/VisibilityAccessPolicy.java#L25) | 결제자와 열람자 분리. 수신자가 접근할 수 없거나 이미 읽을 권리가 있으면 결제 전 차단 | 중 |
| 5 | 시험 요약 노트나 공부 계획표를 사서 내 메모에 복사 | 자료 작성자 | [공유 메모](../src/main/java/spring/study/studio/work/SharedNotes.java#L105) | 판매자가 공개한 버전만 복사. 원본, 편집 이력, 공유 대상은 제외하고 원본 공유 취소와 구매 결과를 분리 | 중 |
| 6 | 같은 작성자의 유료 글을 시리즈로 구매 | 글 작성자 | [구매 내역](../src/main/java/spring/study/board/component/BoardPurchases.java), [글별 구매 기록](../src/main/java/spring/study/board/entity/BoardPurchase.java) | 한 결제로 여러 글을 여는 구조, 구성 고정, 보유 글 차감과 개별 구매 중복 방지 | 중~대 |
| 7 | 유료 스터디 채팅방에 가입 | 개설 시 지정한 운영자 | [채팅방 입장·퇴장](../src/main/java/spring/study/chat/facade/ChatSendFacade.java#L132) | 입장 경로별 결제 확인, 재입장, 방장 변경, 방 폐쇄 시 환불 | 대 |
| 8 | 작가의 지정 글을 30일 동안 열람 | 작가 | [공개 범위와 열람 권한](../src/main/java/spring/study/common/service/VisibilityAccessPolicy.java#L25) | 적용 글과 만료 시각, 검색·피드·사진 권한 일치, 개별 구매 유지. 첫 버전은 직접 연장하는 방식 권장 | 대 |

## 첫 두 기능의 동작 예시

### 작성자 후원

1. 작성자가 후원을 켜고 본인의 활성 입출금 계좌를 지정합니다. 다른 사람에게 계좌번호는 표시하지 않습니다.
2. 글을 볼 수 있는 회원이 금액과 출금 계좌를 고르고 확인합니다. 예를 들어 1,000원 후원을 두 번 직접 승인하면 두 건입니다. 같은 요청이 통신 오류로 재전송되면 한 건입니다.
3. 결제 결과를 양쪽 거래 내역에 후원 보냄·후원 받음으로 표시합니다. 후원으로 유료 본문이 열리지는 않습니다.

### 모임 비용 정산

1. 먼저 결제한 회원이 모임에서 정산 요청을 만듭니다. 참석 응답은 후보 명단으로 사용하고 실제 비용을 나눌 사람과 총액을 확정합니다.
2. 예를 들어 본인 포함 4명이 지출한 36,000원을 나누면 본인 부담은 9,000원이고, 나머지 3명에게 각각 9,000원을 요청합니다. 나누어떨어지지 않는 금액은 요청자가 부담하도록 제안합니다.
3. 각자 본인 몫을 확인하고 승인합니다. 세 명이 납부하면 요청자는 27,000원을 받고 정산이 끝납니다. 본인 몫까지 다시 송금하지 않습니다.
4. 납부 기록은 정산 요청과 납부자 조합으로 한 건만 허용합니다. 한 모임에 식비와 대관료를 따로 요청할 수 있습니다. 첫 납부 이후에는 금액과 명단을 고정하고, 납부 현황은 요청자와 해당 납부자에게만 보여줍니다.

## 먼저 정리할 공통 사항

- **거래 내역**에서 현재 [모든 결제를 게시글 구매·판매로 표시](../src/main/resources/static/js/account/transactions.js#L133)합니다. 후원·정산·콘텐츠 구매를 구분할 목적과 대상 번호를 저장하고 각 상세 화면으로 연결합니다.
- **결제 승인**에는 금액, 상대방, 출금 계좌를 표시합니다. 서버가 대상과 수취 계좌를 다시 확인하고 [요청 번호](../src/main/java/spring/study/account/entity/AccountTransaction.java#L37)가 같은 재시도를 구분합니다. 새 경로에도 [결제 요청 보호](../src/main/java/spring/study/board/config/BoardPaymentSecurity.java#L23)와 [호출 한도](../src/main/java/spring/study/common/component/HttpRatePolicy.java#L65)를 적용합니다.
- **소액 정산**에는 별도의 금액 기준이 필요합니다. [일반 이체](../src/main/java/spring/study/account/facade/AccountFacade.java#L292)는 최소 1만 원이라 위 예시의 9,000원을 보낼 수 없습니다. 정산 요청에 맞는 금액만 결제하도록 하고 일반 이체 한도는 유지합니다.
- **환불 절차**를 별도로 마련해야 합니다. 현재 [거래 내역에서 결제를 취소할 수 없습니다](../src/main/java/spring/study/account/facade/AccountFacade.java#L317). 선불 참가비와 기간권을 도입하기 전에 원거래와 연결한 반환 기록, 중복 환불 방지, 열람·입장 권한 회수 시점을 정합니다.

## 당장 결제를 붙이기 어려운 곳

- **옥상 상점**은 [퀘스트와 낚시로 얻는 코인](../src/main/java/spring/study/studio/roof/RoofActions.java#L109)으로 이미 구매할 수 있고 [운영 규칙](member-studio.md#옥상-운영-규칙)에서 계좌와 분리합니다. 기존 코인과 보상을 유지하고, 별도 외형 상품과 운영 수취 계좌가 정해질 때 검토할 만합니다.
- **추천 영상과 채팅 자료함의 외부 링크**는 회원이 [원본 주소](../README.md#관리자의-추천)를 통해 직접 열 수 있습니다. 결제 대상은 작성자가 만든 해설이나 학습 노트가 적합합니다.
- **그룹 할 일**은 [담당자가 직접 완료하고 다시 열 수 있습니다](../src/main/java/spring/study/studio/social/RoomTask.java#L32). 완료 보상을 도입하려면 의뢰자의 승인과 한 번만 지급하는 절차를 먼저 마련해야 합니다.
