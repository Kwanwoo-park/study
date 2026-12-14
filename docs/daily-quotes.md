# 오늘의 명언

회원이 게시글 홈을 열면 웹과 Android·iOS 앱에 같은 날 같은 문장이 표시됩니다. 기준 시간대는 한국 표준시(`Asia/Seoul`)입니다. 탭과 앱이 다시 활성화될 때도 갱신 시각을 확인합니다.

## 선정과 출처

[명언 목록](../src/main/resources/quotes/daily.tsv)에는 동양과 서양 각 500개가 들어 있습니다. 고전의 문장과 우화의 교훈을 간결하게 풀어 쓴 805개는 화면에 **의역**으로 표시합니다. 번역과 편집에 따라 단어와 장절 번호가 다를 수 있습니다. 책 제목을 누르면 참고한 원문이나 서지 정보로 이동합니다.

| 한국어로 풀어 쓴 자료 | 수 | 참고한 자료 |
| --- | ---: | --- |
| 티루쿠랄 | 153 | [티루발루바르의 시구와 풀이](https://github.com/tk120404/thirukkural/blob/master/thirukkural.json), [위키문헌의 장별 본문](https://en.wikisource.org/wiki/Tirukural) |
| 논어 | 125 | [chinese-poetry의 한문 본문](https://github.com/chinese-poetry/chinese-poetry/blob/master/%E8%AE%BA%E8%AF%AD/lunyu.json)의 편별 문단 순서 |
| 법구경 | 96 | [F. Max Müller 영역본](https://www.gutenberg.org/ebooks/2017) |
| 도덕경 | 68 | [James Legge 영역본](https://www.gutenberg.org/ebooks/216) |
| 라로슈푸코 잠언집 | 123 | [Reflections, or Sentences and Moral Maxims](https://www.gutenberg.org/ebooks/9105) |
| 이솝 우화 | 116 | [The Aesop for Children](https://www.gutenberg.org/ebooks/19994)에 수록된 이야기별 교훈 |
| 명상록 | 85 | [George Long 영역본](https://www.gutenberg.org/ebooks/6920) |
| 에픽테토스 격언집 | 39 | [The Golden Sayings of Epictetus](https://www.gutenberg.org/ebooks/871). 부록의 귀속이 불확실한 단편 11개는 **에픽테토스 전승**으로 표시합니다. |

나머지 195개는 [aphorisms (github.com/jjh2613/aphorisms)](https://github.com/jjh2613/aphorisms/tree/797dc96fe7586aa35920ff6e286db0661239219a)에서 `verified`로 분류한 항목 중 선별했습니다. [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/)에 따라 한국어 문구를 사용하고 작품명은 한국어로 줄여 표기했습니다. 각 항목의 링크는 개별 출처 기록을 가리킵니다. 이 데이터를 다시 배포할 때는 [원 저작자와 기여자의 표기 및 라이선스](https://github.com/jjh2613/aphorisms/blob/797dc96fe7586aa35920ff6e286db0661239219a/data/LICENSE)를 유지합니다.

## 운영과 변경

- 서버가 시작할 때 UTF-8 TSV 파일을 한 번 읽습니다. 각 행은 지역(`E` 또는 `W`), 저자 또는 전승, 작품명과 위치, HTTPS 출처, 표기 유형(`paraphrase` 또는 `aphorisms`), 한국어 문장 순입니다. 머리글은 없습니다.
- 파일은 동서양을 교대로 배치했습니다. 서버는 서울 날짜의 `toEpochDay()`를 행 수로 나눈 나머지를 0부터 시작하는 행 번호로 씁니다. 1,000일마다 한 바퀴 돕니다. 순서나 행 수가 바뀌면 날짜별 문장도 달라지므로 모든 인스턴스에 같은 파일을 배포합니다.
- 웹은 최초 HTML에 명언을 담습니다. 앱과 날짜가 바뀐 웹은 회원용 `GET /api/mobile/daily-quote`를 사용합니다. 응답에는 `date`(서울 기준 날짜), `nextChangeAt`(다음 자정의 Unix 밀리초), `text`, `author`, `source`, `url`, `paraphrased`만 포함됩니다.
- 별도 DB 테이블, 환경 변수, 외부 명언 API 키는 필요하지 않습니다. 목록을 수정하면 `DailyQuotesTest`로 중복, 출처, 순서와 날짜 전환을 검증하고 JAR을 다시 빌드합니다.
