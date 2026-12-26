package com.minsoft.demo;

import com.minsoft.demo.common.ApiException;
import com.minsoft.demo.domain.Reservation;
import com.minsoft.demo.domain.ReservationStatus;
import com.minsoft.demo.domain.ReservationType;
import com.minsoft.demo.dto.DashboardSummaryResponse;
import com.minsoft.demo.dto.FieldErrorItem;
import com.minsoft.demo.dto.ReservationQuery;
import com.minsoft.demo.dto.ReservationRequest;
import com.minsoft.demo.dto.ReservationResponse;
import com.minsoft.demo.repository.ReservationRepository;
import com.minsoft.demo.service.ReservationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * 서비스 단위 테스트(Mockito) — 상태 전이, 중복·동시성(유니크 제약 → 409 변환), 삭제, 대시보드 완료율, CSV 규칙.
 */
@ExtendWith(MockitoExtension.class)
class ReservationServiceTest {

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private static final ZoneOffset KST_OFFSET = ZoneOffset.ofHours(9);
    /** 테스트가 언제 돌아도 '미래'인 희망일시 (오늘 +10일 10:00 KST). */
    private static final OffsetDateTime DESIRED =
            LocalDate.now(KST).plusDays(10).atTime(10, 0).atOffset(KST_OFFSET);
    private static final String SLOT =
            "01000000001|" + DESIRED.atZoneSameInstant(KST).format(DateTimeFormatter.ofPattern("yyyyMMddHHmm"));

    @Mock
    private ReservationRepository repository;

    private ReservationService service;

    @BeforeEach
    void setUp() {
        service = new ReservationService(repository);
    }

    private static OffsetDateTime at(int year, int month, int day, int hour, int minute) {
        return OffsetDateTime.of(year, month, day, hour, minute, 0, 0, KST_OFFSET);
    }

    private static Reservation reservation(long id, ReservationStatus status, OffsetDateTime createdAt) {
        Reservation r = new Reservation();
        r.setId(id);
        r.setReservationNo("R-2026-" + id);
        r.setType(ReservationType.RESERVATION);
        r.setCustomerName("김민수");
        r.setPhone("010-0000-0001");
        r.setPhoneDigits("01000000001");
        r.setTitle("정기 점검 예약");
        r.setDesiredAt(DESIRED);
        r.setStatus(status);
        r.setAssignee("담당 A");
        r.setAmount(120000);
        r.setMemo("오전 통화 희망");
        r.setCreatedAt(createdAt);
        r.setUpdatedAt(createdAt);
        r.setActiveSlot(status == ReservationStatus.CANCELED ? null : SLOT);
        r.setVersion(0L);
        return r;
    }

    private static ReservationRequest request(String phone, String desiredAt) {
        ReservationRequest req = new ReservationRequest();
        req.setType("RESERVATION");
        req.setCustomerName("김민수");
        req.setPhone(phone);
        req.setTitle("방문 점검 예약");
        req.setDesiredAt(desiredAt);
        req.setStatus("RECEIVED");
        req.setAssignee("담당 A");
        req.setAmount(120000);
        req.setMemo("오전 통화 희망");
        return req;
    }

    // ── 상태 전이 ──────────────────────────────────────────────────────────

    @Test
    @DisplayName("상태 전이 — RECEIVED → CONFIRMED → DONE, 상태 라벨과 updatedAt 갱신")
    void changeStatus_movesReceivedToConfirmedToDone() {
        Reservation entity = reservation(1085, ReservationStatus.RECEIVED, at(2026, 12, 23, 17, 12));
        OffsetDateTime before = entity.getUpdatedAt();
        given(repository.findById(1085L)).willReturn(Optional.of(entity));
        given(repository.findByActiveSlot(SLOT)).willReturn(Optional.of(entity));
        given(repository.saveAndFlush(entity)).willReturn(entity);

        ReservationResponse confirmed = service.changeStatus(1085L, "CONFIRMED");
        assertThat(confirmed.status()).isEqualTo("CONFIRMED");
        assertThat(confirmed.statusLabel()).isEqualTo("확정");
        assertThat(entity.getUpdatedAt()).isAfter(before);

        ReservationResponse done = service.changeStatus(1085L, "DONE");
        assertThat(done.status()).isEqualTo("DONE");
        assertThat(done.statusLabel()).isEqualTo("완료");
        assertThat(done.reservationNo()).isEqualTo("R-2026-1085");
    }

    @Test
    @DisplayName("상태 전이 — CANCELED 로 바꾸면 activeSlot 을 비워 같은 연락처·시간의 재접수를 허용한다")
    void changeStatus_canceled_clearsActiveSlot() {
        Reservation entity = reservation(1085, ReservationStatus.CONFIRMED, at(2026, 12, 23, 17, 12));
        given(repository.findById(1085L)).willReturn(Optional.of(entity));
        given(repository.saveAndFlush(entity)).willReturn(entity);

        ReservationResponse canceled = service.changeStatus(1085L, "CANCELED");

        assertThat(canceled.status()).isEqualTo("CANCELED");
        assertThat(canceled.statusLabel()).isEqualTo("취소");
        assertThat(entity.getActiveSlot()).isNull();
        verify(repository, never()).findByActiveSlot(any());
    }

    @Test
    @DisplayName("상태 전이 — 없는 id 는 404 RESERVATION_NOT_FOUND")
    void changeStatus_unknownId_throws404() {
        given(repository.findById(9999L)).willReturn(Optional.empty());

        assertThatThrownBy(() -> service.changeStatus(9999L, "DONE"))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException api = (ApiException) ex;
                    assertThat(api.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(api.getCode()).isEqualTo("RESERVATION_NOT_FOUND");
                    assertThat(api.getMessage()).isEqualTo("이미 삭제된 항목입니다. (id: 9999)");
                });
    }

    @Test
    @DisplayName("상태 전이 — 허용되지 않은 상태 값은 400 INVALID_PARAMETER (+ status 필드 오류)")
    void changeStatus_invalidStatus_throws400() {
        Reservation entity = reservation(1085, ReservationStatus.RECEIVED, at(2026, 12, 23, 17, 12));
        given(repository.findById(1085L)).willReturn(Optional.of(entity));

        assertThatThrownBy(() -> service.changeStatus(1085L, "UNKNOWN"))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException api = (ApiException) ex;
                    assertThat(api.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(api.getCode()).isEqualTo("INVALID_PARAMETER");
                    assertThat(api.getMessage()).isEqualTo("상태 값이 올바르지 않습니다. (UNKNOWN)");
                    assertThat(api.getFieldErrors()).hasSize(1);
                    assertThat(api.getFieldErrors().get(0).field()).isEqualTo("status");
                    assertThat(api.getFieldErrors().get(0).rejectedValue()).isEqualTo("UNKNOWN");
                });
    }

    @Test
    @DisplayName("상태 전이 — 취소였던 건을 다시 활성화할 때 같은 activeSlot 이 다른 건에 있으면 409")
    void changeStatus_reactivateConflict_throws409() {
        Reservation mine = reservation(1085, ReservationStatus.CANCELED, at(2026, 12, 23, 17, 12));
        Reservation other = reservation(1094, ReservationStatus.RECEIVED, at(2026, 12, 26, 9, 0));
        given(repository.findById(1085L)).willReturn(Optional.of(mine));
        given(repository.findByActiveSlot(SLOT)).willReturn(Optional.of(other));

        assertThatThrownBy(() -> service.changeStatus(1085L, "CONFIRMED"))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException api = (ApiException) ex;
                    assertThat(api.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(api.getCode()).isEqualTo("DUPLICATE_RESERVATION");
                    assertThat(api.getMessage()).contains("(R-2026-1094)");
                });
        verify(repository, never()).saveAndFlush(any());
    }

    // ── 등록 · 중복 · 동시성 ────────────────────────────────────────────────

    @Test
    @DisplayName("등록 — 성공 시 saveAndFlush 로 INSERT 하고 응답은 예약번호·activeSlot(연락처|분)을 담는다")
    void create_success_buildsReservationNoAndActiveSlot() {
        given(repository.findByActiveSlot(any())).willReturn(Optional.empty());
        // 실제로는 시퀀스 id 배정 → @PrePersist 가 예약번호를 채운다. 여기서는 그 결과를 흡내 낸다.
        given(repository.saveAndFlush(any(Reservation.class))).willAnswer(invocation -> {
            Reservation r = invocation.getArgument(0);
            r.setId(1094L);
            r.setReservationNo("R-" + OffsetDateTime.now(KST).getYear() + "-1094");
            return r;
        });

        ReservationResponse response = service.create(request("010-0000-0053", DESIRED.toString()));

        assertThat(response.id()).isEqualTo(1094L);
        assertThat(response.reservationNo()).isEqualTo("R-" + OffsetDateTime.now(KST).getYear() + "-1094");
        assertThat(response.typeLabel()).isEqualTo("방문예약");
        assertThat(response.status()).isEqualTo("RECEIVED");
        assertThat(response.statusLabel()).isEqualTo("접수");

        ArgumentCaptor<Reservation> captor = ArgumentCaptor.forClass(Reservation.class);
        verify(repository).saveAndFlush(captor.capture());
        assertThat(captor.getValue().getActiveSlot()).isEqualTo("01000000053|" + DESIRED.atZoneSameInstant(KST).format(DateTimeFormatter.ofPattern("yyyyMMdd")) + "1000");
        assertThat(captor.getValue().getPhoneDigits()).isEqualTo("01000000053");
    }

    @Test
    @DisplayName("등록 — 같은 연락처·같은 분(초 무시)에 취소가 아닌 건이 있으면 409 + 기존 예약번호")
    void create_duplicate_throws409WithExistingNumber() {
        Reservation existing = reservation(1085, ReservationStatus.RECEIVED, at(2026, 12, 23, 17, 12));
        given(repository.findByActiveSlot(SLOT)).willReturn(Optional.of(existing));

        // 초 없이 보내도(yyyy-MM-ddTHH:mm) KST 분으로 해석해 같은 activeSlot 이 된다
        ReservationRequest req = request("010-0000-0001", DESIRED.toLocalDate() + "T10:00");

        assertThatThrownBy(() -> service.create(req))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException api = (ApiException) ex;
                    assertThat(api.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(api.getCode()).isEqualTo("DUPLICATE_RESERVATION");
                    assertThat(api.getMessage()).isEqualTo("같은 연락처·같은 시간에 이미 접수된 예약이 있습니다. (R-2026-1085)");
                    assertThat(api.getFieldErrors()).isEmpty();
                });
        verify(repository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("등록 — 선조회를 통과한 동시 요청이 유니크 인덱스(uk_reservation_active_slot)에 걸리면 409 로 변환")
    void create_raceOnUniqueSlot_translatesTo409() {
        given(repository.findByActiveSlot(any())).willReturn(Optional.empty());
        given(repository.saveAndFlush(any(Reservation.class)))
                .willThrow(new DataIntegrityViolationException("uk_reservation_active_slot"));

        assertThatThrownBy(() -> service.create(request("010-0000-0001", DESIRED.toString())))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException api = (ApiException) ex;
                    assertThat(api.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(api.getCode()).isEqualTo("DUPLICATE_RESERVATION");
                    assertThat(api.getMessage()).isEqualTo("같은 연락처·같은 시간에 이미 접수된 예약이 있습니다.");
                });
    }

    @Test
    @DisplayName("등록 검증 — 과거 희망일시(오늘 00:00 이전)는 422 + desiredAt 필드 오류")
    void create_pastDesiredAt_throws422() {
        ReservationRequest req = request("010-0000-0001", LocalDate.now(KST).minusDays(1) + "T10:00:00+09:00");

        assertThatThrownBy(() -> service.create(req))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException api = (ApiException) ex;
                    assertThat(api.getStatus()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
                    assertThat(api.getCode()).isEqualTo("VALIDATION_ERROR");
                    assertThat(api.getMessage()).isEqualTo("입력값을 확인해 주세요.");
                    assertThat(api.getFieldErrors()).extracting(FieldErrorItem::field).containsExactly("desiredAt");
                    assertThat(api.getFieldErrors().get(0).reason()).isEqualTo("희망 일시는 오늘 00:00 이후로 지정해 주세요.");
                });
        verify(repository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("등록 검증 — 유형이 허용 값이 아니면 422 (type 필드 오류)")
    void create_invalidType_throws422() {
        ReservationRequest req = request("010-0000-0001", DESIRED.toString());
        req.setType("ETC");

        assertThatThrownBy(() -> service.create(req))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException api = (ApiException) ex;
                    assertThat(api.getStatus()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
                    assertThat(api.getFieldErrors()).hasSize(1);
                    assertThat(api.getFieldErrors().get(0).field()).isEqualTo("type");
                    assertThat(api.getFieldErrors().get(0).rejectedValue()).isEqualTo("ETC");
                    assertThat(api.getFieldErrors().get(0).reason()).isEqualTo("유형을 선택해 주세요.");
                });
        verify(repository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("등록 검증 — 희망일시 형식이 깨지면 422 (desiredAt 형식 오류)")
    void create_brokenDesiredAt_throws422() {
        ReservationRequest req = request("010-0000-0001", "2027/01/05 10:00");

        assertThatThrownBy(() -> service.create(req))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException api = (ApiException) ex;
                    assertThat(api.getStatus()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
                    assertThat(api.getFieldErrors().get(0).field()).isEqualTo("desiredAt");
                    assertThat(api.getFieldErrors().get(0).reason()).isEqualTo("희망 일시 형식이 올바르지 않습니다.");
                });
    }

    // ── 수정 · 삭제 ─────────────────────────────────────────────────────────

    @Test
    @DisplayName("수정 — 다른 건이 같은 activeSlot 을 쓰면 409 (자기 자신은 제외)")
    void update_conflictWithAnotherRow_throws409() {
        Reservation mine = reservation(1086, ReservationStatus.RECEIVED, at(2026, 12, 23, 17, 12));
        Reservation other = reservation(1087, ReservationStatus.RECEIVED, at(2026, 12, 24, 9, 0));
        given(repository.findById(1086L)).willReturn(Optional.of(mine));
        given(repository.findByActiveSlot(SLOT)).willReturn(Optional.of(other));

        assertThatThrownBy(() -> service.update(1086L, request("010-0000-0001", DESIRED.toString())))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException api = (ApiException) ex;
                    assertThat(api.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(api.getCode()).isEqualTo("DUPLICATE_RESERVATION");
                    assertThat(api.getMessage()).contains("(R-2026-1087)");
                });
        verify(repository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("수정 — 자기 자신의 activeSlot 은 그대로 두고 다른 필드를 바꾸면 200")
    void update_sameSlot_isAllowed() {
        Reservation mine = reservation(1086, ReservationStatus.RECEIVED, at(2026, 12, 23, 17, 12));
        given(repository.findById(1086L)).willReturn(Optional.of(mine));
        given(repository.findByActiveSlot(SLOT)).willReturn(Optional.of(mine));
        given(repository.saveAndFlush(mine)).willReturn(mine);

        ReservationRequest req = request("010-0000-0001", DESIRED.toString());
        req.setTitle("성능 점검 예약");
        req.setAmount(450000);

        ReservationResponse updated = service.update(1086L, req);

        assertThat(updated.title()).isEqualTo("성능 점검 예약");
        assertThat(updated.amount()).isEqualTo(450000L);
        assertThat(updated.reservationNo()).isEqualTo("R-2026-1086");
        assertThat(mine.getActiveSlot()).isEqualTo(SLOT);
    }

    @Test
    @DisplayName("삭제 — 존재하면 delete·flush, 없는 id(이미 삭제)는 404")
    void delete_thenNotFound() {
        Reservation entity = reservation(1093, ReservationStatus.RECEIVED, at(2026, 12, 26, 12, 47));
        given(repository.findById(1093L)).willReturn(Optional.of(entity));

        service.delete(1093L);

        verify(repository).delete(entity);
        verify(repository).flush();

        given(repository.findById(1093L)).willReturn(Optional.empty());
        assertThatThrownBy(() -> service.delete(1093L))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException api = (ApiException) ex;
                    assertThat(api.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(api.getMessage()).isEqualTo("이미 삭제된 항목입니다. (id: 1093)");
                });
    }

    // ── 대시보드 ───────────────────────────────────────────────────────────

    @Test
    @DisplayName("대시보드 — 완료율 = 완료 ÷ (전체 − 취소) × 100, 최근 7일은 데이터 최신 등록일 기준(경계 포함)")
    void summary_computesDoneRateAndRecent7Days() {
        List<Reservation> rows = new ArrayList<>();
        rows.add(reservation(1, ReservationStatus.DONE, at(2026, 12, 10, 9, 0)));
        rows.add(reservation(2, ReservationStatus.DONE, at(2026, 12, 20, 0, 0)));       // 최근 7일 경계 — 포함
        rows.add(reservation(3, ReservationStatus.CONFIRMED, at(2026, 12, 26, 23, 59))); // 최신 등록일 당일 — 포함
        rows.add(reservation(4, ReservationStatus.RECEIVED, at(2026, 12, 19, 23, 59)));  // 최근 7일 밖
        rows.add(reservation(5, ReservationStatus.CANCELED, at(2026, 12, 22, 12, 0)));   // 포함
        rows.add(reservation(6, ReservationStatus.CANCELED, at(2026, 12, 21, 12, 0)));   // 포함
        given(repository.findAll()).willReturn(rows);

        DashboardSummaryResponse summary = service.summary();

        assertThat(summary.totalCount()).isEqualTo(6);
        assertThat(summary.recent7DaysCount()).isEqualTo(4);
        assertThat(summary.confirmedCount()).isEqualTo(1);
        assertThat(summary.doneRate()).isEqualTo(50.0); // 완료 2 ÷ (6 − 취소 2) = 50.0
        assertThat(summary.byStatus())
                .containsEntry("RECEIVED", 1L)
                .containsEntry("CONFIRMED", 1L)
                .containsEntry("DONE", 2L)
                .containsEntry("CANCELED", 2L);
    }

    @Test
    @DisplayName("대시보드 — 데이터가 비어 있으면 0건·완료율 0.0")
    void summary_emptyData() {
        given(repository.findAll()).willReturn(List.of());

        DashboardSummaryResponse summary = service.summary();

        assertThat(summary.totalCount()).isZero();
        assertThat(summary.recent7DaysCount()).isZero();
        assertThat(summary.confirmedCount()).isZero();
        assertThat(summary.doneRate()).isEqualTo(0.0);
    }

    // ── CSV ────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("CSV — UTF-8 BOM · CRLF · 쉼표/따옴표 이스케이프 · 수식 인젝션(= + - @) 방어")
    void exportCsv_writesBomEscapesAndNeutralizesFormula() throws Exception {
        Reservation r = reservation(1042, ReservationStatus.DONE, at(2026, 11, 27, 18, 12));
        r.setDesiredAt(at(2026, 11, 29, 11, 0));
        r.setTitle("정기 점검, \"긴급\" 요청");
        r.setMemo("=HYPERLINK(\"http://example.invalid\")");
        given(repository.findAll(any(Specification.class), any(Sort.class))).willReturn(List.of(r));

        ReservationQuery query = ReservationQuery.of(null, null, null, null, null, null, null, 0, 100, "createdAt,desc");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        service.exportCsv(query, out);

        byte[] bytes = out.toByteArray();
        assertThat(bytes[0]).isEqualTo((byte) 0xEF);
        assertThat(bytes[1]).isEqualTo((byte) 0xBB);
        assertThat(bytes[2]).isEqualTo((byte) 0xBF);

        String csv = new String(bytes, 3, bytes.length - 3, StandardCharsets.UTF_8);
        assertThat(csv).startsWith("예약번호,유형,고객명,연락처,제목,희망일시,상태,담당자,금액,메모,등록일시\r\n");
        assertThat(csv).contains("\"정기 점검, \"\"긴급\"\" 요청\"");
        assertThat(csv).contains("\"'=HYPERLINK(\"\"http://example.invalid\"\")\"");
        assertThat(csv).contains("2026-11-29 11:00,완료,담당 A,120000,");
        assertThat(csv).endsWith("2026-11-27 18:12\r\n");
        assertThat(csv.split("\r\n")).hasSize(2); // 헤더 + 데이터 1행
    }
}
