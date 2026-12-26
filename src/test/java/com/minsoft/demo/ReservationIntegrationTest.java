package com.minsoft.demo;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.minsoft.demo.domain.Reservation;
import com.minsoft.demo.domain.ReservationStatus;
import com.minsoft.demo.domain.ReservationType;
import com.minsoft.demo.repository.ReservationRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 통합 테스트 — 실제 Spring 컨텍스트 + H2(시드 52건) + MockMvc 로 OpenAPI 9개 오퍼레이션을 끝까지 검증한다.
 * 각 테스트는 트랜잭션 롤백으로 격리된다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ReservationIntegrationTest {

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private static final ZoneOffset KST_OFFSET = ZoneOffset.ofHours(9);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private ReservationRepository reservationRepository;

    // ── 대시보드 · 시드 ─────────────────────────────────────────────────────

    @Test
    @DisplayName("시드 52건 — 대시보드 집계가 정적 데모와 동일 (전체 52 · 최근 7일 14 · 확정 15 · 완료율 33.3% · 17/15/16/4)")
    void dashboard_matchesSeed() throws Exception {
        mockMvc.perform(get("/api/v1/dashboard/summary"))
                .andExpect(status().isOk())
                .andExpect(header().exists("X-Trace-Id"))
                .andExpect(jsonPath("$.totalCount").value(52))
                .andExpect(jsonPath("$.recent7DaysCount").value(14))
                .andExpect(jsonPath("$.confirmedCount").value(15))
                .andExpect(jsonPath("$.doneRate").value(33.3))
                .andExpect(jsonPath("$.byStatus.RECEIVED").value(17))
                .andExpect(jsonPath("$.byStatus.CONFIRMED").value(15))
                .andExpect(jsonPath("$.byStatus.DONE").value(16))
                .andExpect(jsonPath("$.byStatus.CANCELED").value(4));
    }

    // ── 목록 ────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("목록 — 기본 정렬(createdAt desc, 동일 시각은 id desc)과 페이징 봉투(52건 → 6쪽)")
    void list_default() throws Exception {
        mockMvc.perform(get("/api/v1/reservations"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(10))
                .andExpect(jsonPath("$.totalElements").value(52))
                .andExpect(jsonPath("$.totalPages").value(6))
                .andExpect(jsonPath("$.first").value(true))
                .andExpect(jsonPath("$.last").value(false))
                .andExpect(jsonPath("$.content.length()").value(10))
                .andExpect(jsonPath("$.content[0].id").value(1091))
                .andExpect(jsonPath("$.content[0].reservationNo").value("R-2026-1091"))
                .andExpect(jsonPath("$.content[0].createdAt").value("2026-12-26T17:58:00+09:00"))
                .andExpect(jsonPath("$.content[0].desiredAt").value("2027-01-14T17:30:00+09:00"))
                .andExpect(jsonPath("$.content[1].id").value(1093))
                .andExpect(jsonPath("$.content[2].id").value(1092));
    }

    @Test
    @DisplayName("목록 — 상태 다중(RECEIVED,CONFIRMED=32) · 유형(AS=12) · 숫자 키워드(01000000048 → 1건) · 기간(2027-01 = 22건)")
    void list_filters() throws Exception {
        mockMvc.perform(get("/api/v1/reservations").param("status", "RECEIVED,CONFIRMED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(32));

        mockMvc.perform(get("/api/v1/reservations").param("type", "AS"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(12));

        mockMvc.perform(get("/api/v1/reservations").param("q", "01000000048"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].reservationNo").value("R-2026-1089"));

        mockMvc.perform(get("/api/v1/reservations")
                        .param("from", "2027-01-01").param("to", "2027-01-31").param("size", "100"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(22));

        mockMvc.perform(get("/api/v1/reservations").param("sort", "desiredAt,asc").param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(1042));

        mockMvc.perform(get("/api/v1/reservations").param("sort", "amount,desc").param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].amount").value(450000));
    }

    @Test
    @DisplayName("목록 — 잘못된 파라미터는 400 INVALID_PARAMETER 봉투 (page · size · status · type · sort · from)")
    void list_invalidParameters() throws Exception {
        mockMvc.perform(get("/api/v1/reservations").param("page", "-1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"))
                .andExpect(jsonPath("$.message").value("검색 조건을 확인해 주세요. (page)"))
                .andExpect(jsonPath("$.fieldErrors[0].field").value("page"))
                .andExpect(jsonPath("$.fieldErrors[0].rejectedValue").value("-1"))
                .andExpect(jsonPath("$.fieldErrors[0].reason").value("허용되지 않은 값입니다."));

        mockMvc.perform(get("/api/v1/reservations").param("size", "101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("검색 조건을 확인해 주세요. (size)"));

        mockMvc.perform(get("/api/v1/reservations").param("status", "RECEIVED,UNKNOWN"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("검색 조건을 확인해 주세요. (status)"));

        mockMvc.perform(get("/api/v1/reservations").param("type", "ETC"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("검색 조건을 확인해 주세요. (type)"));

        mockMvc.perform(get("/api/v1/reservations").param("sort", "id,asc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("검색 조건을 확인해 주세요. (sort)"));

        mockMvc.perform(get("/api/v1/reservations").param("from", "2026-13-40"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"))
                .andExpect(jsonPath("$.message").value("검색 조건을 확인해 주세요. (from)"));
    }

    // ── 등록 · 중복 · 상태 · 수정 · 삭제 ─────────────────────────────────────

    @Test
    @DisplayName("생애주기 — 201 등록 → 같은 연락처·분 재등록 409 → 상태 변경 → 취소 후 재접수 201 → 수정 200 → 삭제 204 → 404")
    void lifecycle() throws Exception {
        String desiredAt = LocalDate.now(KST).plusDays(14) + "T10:00:00+09:00";
        String body = """
                {"type":"RESERVATION","customerName":"김민수","phone":"010-0000-0053","title":"방문 점검 예약","desiredAt":"%s","assignee":"담당 A","amount":120000,"memo":"오전 통화 희망"}
                """.formatted(desiredAt);

        MvcResult created = mockMvc.perform(post("/api/v1/reservations")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(header().exists("Location"))
                .andExpect(jsonPath("$.status").value("RECEIVED"))
                .andExpect(jsonPath("$.statusLabel").value("접수"))
                .andExpect(jsonPath("$.type").value("RESERVATION"))
                .andExpect(jsonPath("$.typeLabel").value("방문예약"))
                .andReturn();
        JsonNode node = objectMapper.readTree(created.getResponse().getContentAsString(StandardCharsets.UTF_8));
        long id = node.get("id").asLong();
        String reservationNo = node.get("reservationNo").asText();
        assertThat(id).isGreaterThanOrEqualTo(1094L);
        assertThat(reservationNo).isEqualTo("R-" + LocalDate.now(KST).getYear() + "-" + id);
        assertThat(created.getResponse().getHeader("Location")).isEqualTo("/api/v1/reservations/" + id);

        // 같은 연락처 + 같은 분(초 표기만 다름) → 409 + 기존 예약번호
        mockMvc.perform(post("/api/v1/reservations").contentType(MediaType.APPLICATION_JSON)
                        .content(body.replace(desiredAt, desiredAt.replace(":00+09:00", "+09:00"))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DUPLICATE_RESERVATION"))
                .andExpect(jsonPath("$.message").value("같은 연락처·같은 시간에 이미 접수된 예약이 있습니다. (" + reservationNo + ")"));
        JsonNode conflict = objectMapper.readTree(mockMvc.perform(post("/api/v1/reservations")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
        assertThat(conflict.get("traceId").asText()).isNotBlank();
        assertThat(conflict.get("fieldErrors").isArray()).isTrue();
        assertThat(conflict.get("fieldErrors")).isEmpty();

        // 상태 변경: RECEIVED → CONFIRMED → DONE → CANCELED
        mockMvc.perform(patch("/api/v1/reservations/" + id + "/status").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"CONFIRMED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.statusLabel").value("확정"));
        mockMvc.perform(patch("/api/v1/reservations/" + id + "/status").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"DONE\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DONE"))
                .andExpect(jsonPath("$.statusLabel").value("완료"));
        mockMvc.perform(patch("/api/v1/reservations/" + id + "/status").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"CANCELED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELED"))
                .andExpect(jsonPath("$.statusLabel").value("취소"));

        // 취소된 건은 같은 연락처·시간 재접수 가능 (201)
        MvcResult recreated = mockMvc.perform(post("/api/v1/reservations").contentType(MediaType.APPLICATION_JSON).content(body))
                .andReturn();
        System.out.println("DEBUG-RECREATE status=" + recreated.getResponse().getStatus() + " body=" + recreated.getResponse().getContentAsString(StandardCharsets.UTF_8));
        org.junit.jupiter.api.Assertions.assertEquals(201, recreated.getResponse().getStatus());
        long secondId = objectMapper.readTree(recreated.getResponse().getContentAsString(StandardCharsets.UTF_8)).get("id").asLong();
        assertThat(secondId).isNotEqualTo(id);

        // 활성 건이 자리를 차지한 뒤, 취소였던 원래 건을 되살리려 하면 409 (같은 activeSlot)
        mockMvc.perform(patch("/api/v1/reservations/" + id + "/status").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"CONFIRMED\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DUPLICATE_RESERVATION"));

        // 전체 수정(PUT) — 다른 연락처로 바꾸면 겹치지 않는다
        String updated = body.replace("010-0000-0053", "010-0000-0054").replace("\"amount\":120000", "\"amount\":300000");
        mockMvc.perform(put("/api/v1/reservations/" + id).contentType(MediaType.APPLICATION_JSON).content(updated))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.phone").value("010-0000-0054"))
                .andExpect(jsonPath("$.amount").value(300000))
                .andExpect(jsonPath("$.status").value("RECEIVED"))
                .andExpect(jsonPath("$.reservationNo").value(reservationNo));

        // 삭제 204(본문 없음) → 다시 조회하면 404 봉투
        mockMvc.perform(delete("/api/v1/reservations/" + id))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/v1/reservations/" + id))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RESERVATION_NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("이미 삭제된 항목입니다. (id: " + id + ")"));
    }

    @Test
    @DisplayName("검증 — 과거 희망일시 422(desiredAt) · 잘못된 휴대폰 형식 422(phone) · 잘못된 상태 값 400(status)")
    void validationAndBadStatus() throws Exception {
        String past = LocalDate.now(KST).minusDays(2) + "T10:00:00+09:00";
        mockMvc.perform(post("/api/v1/reservations").contentType(MediaType.APPLICATION_JSON).content("""
                        {"type":"RESERVATION","customerName":"김민수","phone":"010-0000-0055","title":"방문 점검 예약","desiredAt":"%s"}
                        """.formatted(past)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.message").value("입력값을 확인해 주세요."))
                .andExpect(jsonPath("$.fieldErrors[0].field").value("desiredAt"))
                .andExpect(jsonPath("$.fieldErrors[0].reason").value("희망 일시는 오늘 00:00 이후로 지정해 주세요."));

        mockMvc.perform(post("/api/v1/reservations").contentType(MediaType.APPLICATION_JSON).content("""
                        {"type":"INQUIRY","customerName":"김민수","phone":"010-12","title":"문의","desiredAt":"2026-12-30T10:00:00+09:00"}
                        """))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("phone"))
                .andExpect(jsonPath("$.fieldErrors[0].rejectedValue").value("010-12"));

        mockMvc.perform(patch("/api/v1/reservations/1085/status").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"UNKNOWN\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"))
                .andExpect(jsonPath("$.message").value("상태 값이 올바르지 않습니다. (UNKNOWN)"));
    }

    // ── CSV ────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("CSV 내보내기 — UTF-8 BOM · text/csv;charset=UTF-8 · Content-Disposition · 완료 16행")
    void exportCsv_streamsUtf8Bom() throws Exception {
        MvcResult started = mockMvc.perform(get("/api/v1/reservations/export").param("status", "DONE"))
                .andExpect(request().asyncStarted())
                .andReturn();
        MvcResult completed = mockMvc.perform(asyncDispatch(started))
                .andExpect(status().isOk())
                .andReturn();

        MockHttpServletResponse response = completed.getResponse();
        assertThat(response.getContentType()).isEqualTo("text/csv;charset=UTF-8");
        assertThat(response.getHeader("Content-Disposition")).matches("attachment; filename=\"reservations_\\d{8}_\\d{4}\\.csv\"");

        byte[] bytes = response.getContentAsByteArray();
        assertThat(bytes.length).isGreaterThan(3);
        assertThat(bytes[0]).isEqualTo((byte) 0xEF);
        assertThat(bytes[1]).isEqualTo((byte) 0xBB);
        assertThat(bytes[2]).isEqualTo((byte) 0xBF);

        String[] lines = new String(bytes, 3, bytes.length - 3, StandardCharsets.UTF_8).split("\r\n");
        assertThat(lines[0]).isEqualTo("예약번호,유형,고객명,연락처,제목,희망일시,상태,담당자,금액,메모,등록일시");
        assertThat(lines).hasSize(17); // 헤더 + 완료 16건
        assertThat(lines[1]).startsWith("R-2026-");
        assertThat(lines[1]).contains(",완료,");
    }

    // ── DB 제약 ─────────────────────────────────────────────────────────────

    @Test
    @DisplayName("DB 유니크 인덱스 — 서비스 선조회를 우회한 같은 active_slot 두 번째 INSERT 도 DB 가 거부한다")
    void uniqueIndex_blocksDuplicateActiveSlot() {
        reservationRepository.saveAndFlush(newEntity("R-TEST-0001", "010-0000-0056"));

        assertThatThrownBy(() -> reservationRepository.saveAndFlush(newEntity("R-TEST-0002", "010-0000-0056")))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private static Reservation newEntity(String reservationNo, String phone) {
        OffsetDateTime when = OffsetDateTime.of(2099, 12, 31, 10, 10, 0, 0, KST_OFFSET);
        OffsetDateTime now = OffsetDateTime.now(KST).withNano(0);
        Reservation r = new Reservation();
        r.setReservationNo(reservationNo);
        r.setType(ReservationType.RESERVATION);
        r.setCustomerName("제약검증");
        r.setPhone(phone);
        r.setPhoneDigits(phone.replaceAll("\\D", ""));
        r.setTitle("유니크 인덱스 검증");
        r.setDesiredAt(when);
        r.setStatus(ReservationStatus.RECEIVED);
        r.setAssignee("담당 A");
        r.setAmount(0L);
        r.setMemo("");
        r.setCreatedAt(now);
        r.setUpdatedAt(now);
        r.setActiveSlot(phone.replaceAll("\\D", "") + "|209912311010");
        return r;
    }
}
