# 트러블슈팅 1장 — Ops Demo API

운영에서 실제로 터지는 세 가지를, 이 저장소가 **어떻게 막고 어떻게 테스트로 증명하는지**만 적었습니다.
(모든 데이터는 가상이고, 아래 예시의 연락처는 예시 전용 `010-0000-00XX` 대역입니다.)

| # | 증상 | 한 줄 해법 | 증명하는 테스트 |
|---|---|---|---|
| ① | 같은 고객·같은 시간에 예약이 **두 건** 생긴다 (동시 더블 클릭·재시도) | `active_slot` 유니크 인덱스 + `DataIntegrityViolationException` → 409 변환 | `ReservationServiceTest.create_raceOnUniqueSlot_translatesTo409`, `ReservationIntegrationTest.uniqueIndex_blocksDuplicateActiveSlot`, `lifecycle` |
| ② | 내려받은 CSV가 **엑셀에서 한글이 깨지고**, 메모가 `=HYPERLINK(...)`면 **수식으로 실행**된다 | UTF-8 BOM(`EF BB BF`) + CRLF 스트림, `= + - @`로 시작하는 셀은 앞에 `'` | `ReservationServiceTest.exportCsv…`, `ReservationIntegrationTest.exportCsv_streamsUtf8Bom`, `ReservationControllerTest.export_returnsCsvWithUtf8Bom` |
| ③ | 오류는 났는데 **어느 요청인지** 로그와 화면을 못 잇는다 / `traceId`가 다음 요청에 **새어 나간다** | `TraceIdFilter`가 요청마다 `MDC.put` → `finally { MDC.remove }`, 헤더 `X-Trace-Id`·봉투 `traceId`·로그 패턴을 같은 값으로 | `ReservationControllerTest.create_invalidBody_returns422`(헤더 = 본문), `health_returnsUp`(헤더 존재) |

---

## ① 동일 고객·일시 중복 예약 — "조회했는데 왜 두 건이 들어가나"

**증상**
- 같은 연락처로 같은 희망일시를 두 번 접수하면 409가 나야 하는데, 동시에 두 요청(더블 클릭·네트워크 재시도)이 들어오면 두 건 모두 201로 저장된다.
- 또는 반대로, 애플리케이션에서만 막으면 다른 경로(배치·관리자 도구)로 들어온 요청은 막지 못한다.

**원인**
- `exists` 조회 → 없으면 INSERT 는 **TOCTOU(확인과 사용 사이의 틈)** 다. 두 트랜잭션이 함께 "없음"을 보고 함께 INSERT 한다.
- 트랜잭션 격리 수준(READ COMMITTED)만으로는 "같은 값이 없다"는 조건을 잠글 수 없다. 조건부 유니크 인덱스도 표준 SQL에는 없다.

**해법 (두 겹)**
1. **친절한 1차 검사** — `ReservationService.create()` 가 `findByActiveSlot(slot)` 로 먼저 찾아 기존 예약번호까지 안내한다.
   ```
   같은 연락처·같은 시간에 이미 접수된 예약이 있습니다. (R-2026-1085)   ← 409 DUPLICATE_RESERVATION
   ```
2. **DB가 보장하는 2차 방어** — `reservation.active_slot` 컬럼에 **유니크 인덱스** `uk_reservation_active_slot`.

   | 컬럼 | 값 | 비고 |
   |---|---|---|
   | `phone_digits` | `01000000044` | 연락처에서 숫자만 (하이픈 무시) |
   | `active_slot` | `01000000044\|202612281000` | **취소가 아닌 행만**. `CANCELED` 행은 `NULL` |

   - 비교 단위는 **KST 기준 분(分)** — 초 이하는 버린다(`yyyyMMddHHmm`). 정적 데모·OpenAPI의 "같은 희망일시(분 단위)" 정의와 같다.
   - 취소(CANCELED)는 `active_slot = NULL` 로 비워 같은 시간대 **재접수를 허용**한다. H2(및 PostgreSQL·MySQL)의 유니크 인덱스는 `NULL` 을 서로 다른 값으로 보므로, 취소 건이 여러 개여도 제약에 걸리지 않는다. → 부분 유니크 인덱스(`WHERE status <> 'CANCELED'`)를 지원하지 않는 DB에서도 같은 논리를 쓸 수 있다.
   - INSERT·UPDATE 가 유니크 제약에 걸리면 Spring 이 `DataIntegrityViolationException` 으로 번역한다. 서비스는 그것을 **같은 409 봉투**로 변환한다.
     ```java
     try {
         repository.saveAndFlush(entity);
     } catch (DataIntegrityViolationException e) {
         // 선조회와 INSERT 사이에 다른 요청이 같은 activeSlot 을 먼저 커밋한 경쟁 조건.
         throw duplicateRace();   // 409 DUPLICATE_RESERVATION (경쟁 시엔 예약번호 없이)
     }
     ```
   - 같은 규칙을 **수정(PUT)·상태 되살리기(PATCH)** 에도 적용한다: 다른 건이 같은 `activeSlot` 을 쓰면 409, 자기 자신은 제외(`filter(other -> !other.getId().equals(id))`).
   - 행 단위 동시 수정은 `@Version` 낙관적 락으로 따로 막는다 → `ObjectOptimisticLockingFailureException` → `409 CONCURRENT_MODIFICATION`.

**왜 예약번호까지 안내하지 못하는 경쟁 실패가 있나**
- 유니크 제약 위반이 난 뒤에는 그 트랜잭션이 이미 rollback-only 라서 기존 예약번호를 다시 조회할 수 없다. 그래서 경쟁 실패 메시지는 번호 없이 같은 코드(`DUPLICATE_RESERVATION`)로 돌려주고, 화면은 "새로고침하면 목록에 보인다"로 처리한다. (원하면 `REQUIRES_NEW` 조회로 번호를 붙일 수 있지만, 데모 범위에선 두 번째 DB 연결이 더 비싸다.)

**검증**
- `ReservationServiceTest.create_raceOnUniqueSlot_translatesTo409` — 선조회는 비었는데 `saveAndFlush` 가 `DataIntegrityViolationException` 을 던지는 상황을 만들어 409로 바뀌는지 확인.
- `ReservationIntegrationTest.uniqueIndex_blocksDuplicateActiveSlot` — 서비스 선조회를 우회해 **같은 `active_slot` 을 직접 두 번 INSERT** → DB가 거부하는지 확인.
- `ReservationIntegrationTest.lifecycle` — 등록 201 → 같은 연락처·분 재등록 409 → 취소 → 재등록 201 → 되살리기 409.

**리뷰에서 한 줄**
> 중복 판정 키를 앱 로직이 아니라 **유니크 인덱스**로 못 박았고, 제약 위반을 도메인 오류(409)로 번역했습니다. 취소 행만 `NULL` 로 빼서 "취소 후 재접수" 요구사항과 충돌하지 않습니다.

---

## ② CSV 한글 깨짐 & 수식 인젝션 — "다운로드 파일이 엑셀에서 깨지거나, 메모가 수식으로 실행된다"

**증상**
- UTF-8 로 쓴 CSV를 엑셀에서 열면 한글 고객명·제목이 `??`·`ù` 로 깨진다.
- 내보낸 CSV의 메모 칸이 `=HYPERLINK("http://…")`, `=cmd|…`, `+1+1`, `-2+3`, `@SUM(A1)` 로 시작하면 **엑셀이 셀을 수식으로 해석**한다. 고객이 입력한 메모가 그대로 파일이 되어 열람자 PC에서 실행되는 경로(CSV 인젝션)다.

**원인**
- 엑셀은 BOM 없는 CSV를 시스템 ANSI 코드페이지(한국어 Windows = CP949)로 읽는다. 파일이 UTF-8 이면 깨진다.
- CSV는 값과 수식을 구분하는 타입 정보가 없다. `=` 로 시작하는 문자열은 그대로 수식이 된다.

**해법**
1. **인코딩** — 응답 본문 맨 앞에 UTF-8 BOM 3바이트(`EF BB BF`, 자바 `'\uFEFF'`)를 쓰고, `Content-Type: text/csv;charset=UTF-8`, 행 구분은 CRLF(`\r\n`)로 맞춘다. 파일명은 `Content-Disposition: attachment; filename="reservations_20261226_1840.csv"` (KST 시각).
   ```java
   writer.write('\uFEFF');                    // 엑셀이 UTF-8로 인식
   writer.write(String.join(",", CSV_HEADER));
   writer.write("\r\n");
   ```
2. **이스케이프** — 쉼표·큰따옴표·줄바꿈이 있으면 `"` 로 감싸고 내부 `"` 는 `""` 로 (RFC 4180).
3. **수식 인젝션 방어** — 셀 값이 `= + - @ \t \r` 로 시작하면 작은따옴표(`'`)를 앞에 붙여 **텍스트**로 만든다.
   ```java
   static String csvCell(String value) {
       String text = value == null ? "" : value;
       if (!text.isEmpty() && "=+-@\t\r".indexOf(text.charAt(0)) >= 0) {
           text = "'" + text;
       }
       if (text.contains(",") || text.contains("\"") || text.contains("\n") || text.contains("\r")) {
           return "\"" + text.replace("\"", "\"\"") + "\"";
       }
       return text;
   }
   ```
   - 숫자(금액)는 서버가 만든 `long`, 날짜는 `yyyy-MM-dd HH:mm`, 예약번호·연락처는 `R-…`·`010-…` 로 시작하므로 정상 값에는 `'` 가 붙지 않는다. **사용자 자유 입력(메모·제목·고객명·담당자)만** 영향을 받는다.
   - `-` 로 시작하는 정상 메모(`- 오전 통화 희망`)도 텍스트로 보이게 `'` 가 붙는다 — 엑셀에서 `'` 는 표시되지 않고 값만 보인다.
4. **스트리밍** — 목록과 같은 필터·정렬을 적용한 **전체 결과**를 `StreamingResponseBody` 로 흘려보낸다. 행이 수만 건이 되어도 힙에 전부 쌓지 않는다. (컨트롤러 `ReservationController.export()` → `ReservationService.exportCsv(query, out)`, `@Transactional(readOnly = true)` 안에서 조회 후 행 단위로 write.)

**검증**
- `ReservationServiceTest.exportCsv_writesBomEscapesAndNeutralizesFormula` — 첫 3바이트 `EF BB BF`, 헤더·CRLF, `"정기 점검, ""긴급"" 요청"`, `"'=HYPERLINK(""…"")"`, 날짜·상태·금액 순서.
- `ReservationIntegrationTest.exportCsv_streamsUtf8Bom` — `status=DONE` 16건 + 헤더 = 17줄, `text/csv;charset=UTF-8`, 파일명 패턴.
- `ReservationControllerTest.export_returnsCsvWithUtf8Bom` — MVC 비동기 디스패치 후에도 BOM·헤더가 유지되는지.

**리뷰에서 한 줄**
> "CSV 한글 깨짐"은 BOM 한 줄로 끝나지만, **내보내는 파일이 공격 표면**이 될 수 있어서 수식 시작 문자를 텍스트로 고정했습니다. 둘 다 테스트로 바이트 단위까지 확인합니다.

---

## ③ traceId — MDC 누수 방지와 오류·로그·헤더 한 줄 연결

**증상**
- 장애 문의가 "오류 코드가 xxx예요"로 오면 어느 요청인지 못 찾는다.
- 반대로 `MDC.put("traceId")` 만 하고 지우지 않으면, **톰캣 스레드가 재사용**될 때 다음 요청의 로그에 이전 요청의 `traceId` 가 찍힌다. 로그가 요청 간에 섞여 추적이 오히려 불가능해진다.

**원인**
- MDC 는 `ThreadLocal` 기반이다. 서블릿 컨테이너는 스레드 풀을 재사용하므로 요청이 끝날 때 정리하지 않으면 값이 남는다.
- 예외가 필터 밖(`@RestControllerAdvice`)에서 처리되므로, 필터가 값을 지우기 전에 응답을 만들어야 같은 `traceId` 가 봉투에 들어간다.

**해법** — `common/TraceIdFilter.java` (`OncePerRequestFilter`, `@Order(HIGHEST_PRECEDENCE)`)
```java
String traceId = resolveTraceId(request.getHeader(TRACE_ID_HEADER));
MDC.put(MDC_KEY, traceId);
response.setHeader(TRACE_ID_HEADER, traceId);
try {
    filterChain.doFilter(request, response);
} finally {
    MDC.remove(MDC_KEY);          // 스레드 풀 누수 방지 — 정상·예외 모두
}
```
- **생성** — 8자리 소문자 hex (`ThreadLocalRandom`). 정적 데모의 `b7e1c0d2` 예시와 같은 형식.
- **이어받기** — 클라이언트가 `X-Trace-Id` 를 보냈고 `^[0-9a-fA-F]{8,32}$` 일 때만 그대로 사용한다. 임의 문자열(줄바꿈·긴 텍스트)을 그대로 받으면 로그 인젝션·헤더 오염이 되므로, 형식이 다르면 새로 만든다.
- **오류 봉투** — `GlobalExceptionHandler` 가 응답을 만들 때 `TraceIdFilter.currentTraceId()`(MDC 값)를 `ErrorResponse.traceId` 에 넣는다. 응답 헤더 `X-Trace-Id` 와 **같은 값**이라 화면에 보이는 JSON 만으로 로그를 찾을 수 있다.
- **로그** — `application.yml` 의 `logging.pattern.level: "%5p [%X{traceId:-}]"` 로 모든 로그 줄에 `[traceId]` 가 붙는다. 처리되지 않은 예외(`500 INTERNAL_ERROR`)도 같은 값으로 `log.error("[{}] unhandled exception", …)`.
- **비동기 주의** — CSV 내보내기는 `StreamingResponseBody` 라 다른 스레드에서 본문을 쓴다. 헤더(`X-Trace-Id`)는 필터 스레드에서 이미 확정됐고, 비동기 스레드의 MDC 는 비어 있다. 비동기 로그까지 같은 id 로 묶어야 하면 `TaskDecorator` 로 MDC 를 복사해야 한다(현재 데모는 비동기 스레드에서 업무 로그를 남기지 않는다).

**검증**
- `ReservationControllerTest.create_invalidBody_returns422` — 422 봉투의 `traceId` 가 응답 헤더 `X-Trace-Id` 와 같고 `[0-9a-f]{8}` 형식.
- `ReservationControllerTest.health_returnsUp` — 성공 응답에도 `X-Trace-Id` 가 붙는다.
- `ReservationIntegrationTest.lifecycle` — 409 봉투에 `traceId` 가 있고 `fieldErrors` 는 빈 배열.

**리뷰에서 한 줄**
> `traceId` 는 응답 헤더·오류 봉투·서버 로그를 잇는 키로 고정했고, `ThreadLocal` 정리는 `try/finally` 로 강제했습니다. 외부 입력은 hex 형식만 받아 로그 인젝션을 막습니다.

---

## 부록 — 이 저장소를 검증하는 방법

| 명령 | 무엇을 확인하나 |
|---|---|
| `./gradlew test` | 35개 테스트 (JUnit 5 · MockMvc · Mockito · `@SpringBootTest` + H2) |
| `python3 scripts/privacy_check.py` | 개인정보·실회사 문구 0건, 연락처가 `010-0000-00XX` 규칙인지 |
| `./gradlew bootRun` | `http://localhost:8080` (정적 데모 UI) · `/swagger-ui.html` · `/v3/api-docs` |
| `.github/workflows/ci.yml` | push/PR 마다 위 검사를 같은 순서로 실행, 테스트 리포트를 artifact 로 업로드 |

관련 API 계약: [`openapi.json`](../src/main/resources/static/openapi.json) · 아키텍처: [`architecture.png`](architecture.png)
