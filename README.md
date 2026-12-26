# minsoft-api-demo — Ops Demo API (문의·예약 통합 관리자)

정적 데모 **[minsoft-ops-demo.pages.dev](https://minsoft-ops-demo.pages.dev)** 와 **같은 OpenAPI 3.0.1 계약**을 Spring Boot 3.3.5 (Java 17) + Spring Data JPA + H2 로 구현한 API 서버입니다. 서버 배포 없이 `./gradlew test` 한 번으로 검증됩니다.

## 핵심 요약 (7줄)

1. `openapi.json` 의 **경로 6개 · 오퍼레이션 9개**(목록·등록·CSV·단건·수정·삭제·상태 변경 · 대시보드 · health)를 1:1로 구현했습니다.
2. 모든 오류는 **공통 봉투** `{timestamp, status, code, message, path, traceId, fieldErrors}` — 422 `VALIDATION_ERROR` · 409 `DUPLICATE_RESERVATION` · 404 `RESERVATION_NOT_FOUND` · 400 `INVALID_PARAMETER`.
3. 요청마다 `TraceIdFilter` 가 `traceId` 를 만들어 **응답 헤더 `X-Trace-Id` · 오류 봉투의 `traceId` · 서버 로그 `[traceId]`** 를 같은 값으로 잇습니다 (`try/finally` 로 MDC 정리).
4. 중복 예약은 **선조회 + DB 유니크 인덱스(`uk_reservation_active_slot`) + `DataIntegrityViolationException` → 409 변환**으로 동시 요청에서도 막습니다. 행 수정 충돌은 `@Version` 낙관적 락으로 잡습니다.
5. CSV 내보내기는 **UTF-8 BOM 스트리밍** + RFC 4180 이스케이프 + **수식 인젝션 방어**(`= + - @` 로 시작하는 셀 앞에 `'`).
6. 테스트 **35개** (JUnit 5 · `@WebMvcTest` 8 · Mockito 17 · `@SpringBootTest`+H2 8 · 도메인 2)를 GitHub Actions CI(`.github/workflows/ci.yml`)가 매 push 마다 실행하고 리포트를 artifact 로 남깁니다.
7. 시드 **52건**은 정적 데모와 같은 값(id 1042–1093)이고 **전부 가상 데이터**입니다 — 가상 인명, 예시 전용 `010-0000-00XX` 대역. 집계도 데모와 같습니다: 전체 52 · 최근 7일 14 · 확정 15 · 완료율 33.3%.

| 구분 | 링크 |
|---|---|
| 라이브 데모 (정적, 서버 0) | <https://minsoft-ops-demo.pages.dev> |
| API 계약 (OpenAPI 3.0.1) | [`src/main/resources/static/openapi.json`](src/main/resources/static/openapi.json) |
| 아키텍처 1장 | [`docs/architecture.png`](docs/architecture.png) |
| 트러블슈팅 1장 | [`docs/troubleshooting.md`](docs/troubleshooting.md) |

## 아키텍처

![Ops Demo API 아키텍처](docs/architecture.png)

## 엔드포인트 (6 paths · 9 operations)

| Method | Path | operationId | 설명 | 주요 응답 |
|---|---|---|---|---|
| GET | `/api/v1/health` | `health` | 상태 확인 | 200 `{status, version, time}` |
| GET | `/api/v1/dashboard/summary` | `dashboardSummary` | 요약 지표 | 200 `DashboardSummary` |
| GET | `/api/v1/reservations` | `listReservations` | 목록 조회 (`q`·`status`·`type`·`from`·`to`·`createdFrom`·`createdTo`·`page`·`size`·`sort`) | 200 `PageReservationResponse` · 400 |
| POST | `/api/v1/reservations` | `createReservation` | 등록 | 201 + `Location` · 400 · 409 · 422 |
| GET | `/api/v1/reservations/export` | `exportReservations` | CSV 내보내기 (UTF-8 BOM, 같은 필터 전체) | 200 `text/csv;charset=UTF-8` · 400 |
| GET | `/api/v1/reservations/{id}` | `getReservation` | 단건 조회 | 200 · 404 |
| PUT | `/api/v1/reservations/{id}` | `updateReservation` | 전체 수정 | 200 · 404 · 409 · 422 |
| DELETE | `/api/v1/reservations/{id}` | `deleteReservation` | 삭제 | 204 · 404 |
| PATCH | `/api/v1/reservations/{id}/status` | `changeStatus` | 상태 변경 (`RECEIVED`·`CONFIRMED`·`DONE`·`CANCELED`) | 200 · 400 · 404 |

- `sort`: `createdAt,desc`(기본) · `desiredAt,asc` · `amount,desc` (동일 값이면 id 내림차순)
- `status`: 콤마로 다중 지정 가능 (`RECEIVED,CONFIRMED`)
- 오류 봉투 예시 (422):
  ```json
  {"timestamp":"2026-12-26T18:40:12+09:00","status":422,"code":"VALIDATION_ERROR",
   "message":"입력값을 확인해 주세요.","path":"/api/v1/reservations","traceId":"b7e1c0d2",
   "fieldErrors":[{"field":"phone","rejectedValue":"010-12","reason":"휴대폰 번호는 010-0000-0000 형식으로 입력해 주세요."}]}
  ```

## 로컬 실행 (3줄)

```bash
git clone <저장소 URL> && cd minsoft-api-demo
./gradlew test        # 테스트 35개 (JDK 17)
./gradlew bootRun     # http://localhost:8080 (데모 UI) · /swagger-ui.html · /v3/api-docs
```

- 실행하면 정적 데모 화면(`/`), Swagger UI(`/swagger-ui.html`), 생성 문서(`/v3/api-docs`)가 함께 뜹니다.
- H2 인메모리라 재시작하면 시드 52건으로 초기화됩니다.
- 검증 환경: Temurin JDK 17.0.21 · Gradle Wrapper 8.10.2 · Spring Boot 3.3.5 · H2 2.2 · springdoc-openapi 2.6.0.

## 프로젝트 구조

```text
minsoft-api-demo
├─ build.gradle · settings.gradle · gradlew · gradlew.bat · gradle/wrapper/
├─ .github/workflows/ci.yml               # JDK 17 · privacy check · ./gradlew test · 리포트 artifact
├─ scripts/privacy_check.py               # 개인정보·실회사 문구 0건 + 연락처 규칙 검사
├─ docs/
│  ├─ architecture.png                    # 아키텍처 1장
│  └─ troubleshooting.md                  # ①중복 409 경쟁 ②CSV 깨짐·수식 인젝션 ③traceId MDC
├─ src/main/java/com/minsoft/demo/
│  ├─ DemoApplication.java
│  ├─ common/       TraceIdFilter · GlobalExceptionHandler · ApiException
│  ├─ config/       OpenApiConfig
│  ├─ controller/   ReservationController · DashboardController · HealthController
│  ├─ domain/       Reservation · ReservationStatus · ReservationType
│  ├─ dto/          ReservationRequest · ReservationResponse · StatusUpdateRequest · ReservationQuery
│  │                PageResponse · DashboardSummaryResponse · ErrorResponse · FieldErrorItem · HealthResponse
│  ├─ repository/   ReservationRepository            # JpaRepository + JpaSpecificationExecutor
│  └─ service/      ReservationService               # @Transactional · 중복 409 · 상태 전이 · CSV 스트림
├─ src/main/resources/
│  ├─ application.yml · schema.sql · data.sql        # 시드 52건 (가상 데이터)
│  └─ static/index.html · openapi.json               # 정적 데모 사본 + API 계약
└─ src/test/java/com/minsoft/demo/
   ├─ ReservationControllerTest.java     # @WebMvcTest — 201 · 422 · 409 · 404 · CSV BOM · 목록 · 대시보드 · health
   ├─ ReservationServiceTest.java        # Mockito — 상태 전이 · 중복 · 경쟁 409 변환 · 삭제 · 완료율 · CSV
   ├─ ReservationIntegrationTest.java    # @SpringBootTest + H2 — 시드 52건 · 필터 · 400 · 생애주기 · CSV · 유니크 인덱스
   └─ domain/ReservationTest.java        # @PrePersist — 예약번호 R-{연도}-{id}
```

## 설계 메모

- **중복 예약 키** — `active_slot = "{연락처 숫자}|{KST yyyyMMddHHmm}"`. 취소(`CANCELED`) 행은 `NULL` 로 두어 유니크 인덱스가 재접수를 막지 않습니다. 비교는 초 이하를 버린 분 단위입니다. `[→ 트러블슈팅 ①](docs/troubleshooting.md)`
- **대시보드 "최근 7일"** — 현재 날짜가 아니라 데이터의 최신 등록일(KST)을 기준일로 계산해, 언제 열어도 같은 숫자가 나옵니다. 완료율 = 완료 ÷ (전체 − 취소) × 100, 소수 첫째 자리 반올림. `[→ 트러블슈팅 ②](docs/troubleshooting.md)`
- **CSV** — UTF-8 BOM(`EF BB BF`)·CRLF·RFC 4180 이스케이프·수식 인젝션 가드, `StreamingResponseBody` 스트리밍.
- **traceId** — 생성(8자리 hex) → `MDC` → `X-Trace-Id` 헤더 → 오류 봉투 `traceId` → 로그 `[traceId]`. `finally { MDC.remove }`. `[→ 트러블슈팅 ③](docs/troubleshooting.md)`
- **검증 요약** — `./gradlew test` 35개 통과 (컨트롤러 8 · 서비스 17 · 통합 8 · 도메인 2), `python3 scripts/privacy_check.py` 0건.

## 데이터

모든 데이터는 **가상**입니다. 고객명은 가상 인명(김민준·이서연 등 52명), 연락처는 예시 전용 `010-0000-00XX` 대역이며 실존 인물·업체와 무관합니다. 시드의 id·유형·상태·일시·금액·제목·메모는 정적 데모(`minsoft-ops-demo`)의 52건과 같습니다.

## 라이선스

[MIT](LICENSE)
