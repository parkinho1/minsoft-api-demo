package com.minsoft.demo;

import com.minsoft.demo.common.ApiException;
import com.minsoft.demo.controller.DashboardController;
import com.minsoft.demo.controller.HealthController;
import com.minsoft.demo.controller.ReservationController;
import com.minsoft.demo.dto.DashboardSummaryResponse;
import com.minsoft.demo.dto.PageResponse;
import com.minsoft.demo.dto.ReservationResponse;
import com.minsoft.demo.service.ReservationService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 컨트롤러 슬라이스 테스트(@WebMvcTest) — 서비스는 Mock.
 * OpenAPI 계약의 201 등록, 422 검증 실패, 409 중복, 404 없음 + CSV UTF-8 BOM 스트리밍을 검증한다.
 */
@WebMvcTest(controllers = {ReservationController.class, DashboardController.class, HealthController.class})
class ReservationControllerTest {

    private static final String VALID_BODY = """
            {
              "type": "RESERVATION",
              "customerName": "김민수",
              "phone": "010-0000-0053",
              "title": "방문 점검 예약",
              "desiredAt": "2026-12-30T10:00:00+09:00",
              "assignee": "담당 A",
              "amount": 120000,
              "memo": "오전 통화 희망"
            }
            """;

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private ReservationService reservationService;

    private static ReservationResponse sampleResponse() {
        OffsetDateTime when = OffsetDateTime.of(2026, 12, 30, 10, 0, 0, 0, ZoneOffset.ofHours(9));
        OffsetDateTime created = OffsetDateTime.of(2026, 12, 26, 9, 12, 0, 0, ZoneOffset.ofHours(9));
        return new ReservationResponse(1094L, "R-2026-1094", "RESERVATION", "방문예약", "김민수", "010-0000-0053",
                "방문 점검 예약", when, "RECEIVED", "접수", "담당 A", 120000L, "오전 통화 희망", created, created);
    }

    @Test
    @DisplayName("POST 등록 — 201 Created · Location 헤더 · X-Trace-Id 헤더")
    void create_returns201() throws Exception {
        given(reservationService.create(any())).willReturn(sampleResponse());

        mockMvc.perform(post("/api/v1/reservations").contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/v1/reservations/1094"))
                .andExpect(header().exists("X-Trace-Id"))
                .andExpect(jsonPath("$.id").value(1094))
                .andExpect(jsonPath("$.reservationNo").value("R-2026-1094"))
                .andExpect(jsonPath("$.type").value("RESERVATION"))
                .andExpect(jsonPath("$.typeLabel").value("방문예약"))
                .andExpect(jsonPath("$.status").value("RECEIVED"))
                .andExpect(jsonPath("$.statusLabel").value("접수"))
                .andExpect(jsonPath("$.desiredAt").value("2026-12-30T10:00:00+09:00"));
    }

    @Test
    @DisplayName("POST 검증 실패 — 422 VALIDATION_ERROR 봉투 · 필드 오류 · traceId(헤더=본문)")
    void create_invalidBody_returns422() throws Exception {
        String body = """
                {"type":"RESERVATION","customerName":"김민수","phone":"010-12","title":"방문 점검 예약"}
                """;

        MvcResult result = mockMvc.perform(post("/api/v1/reservations")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.status").value(422))
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.message").value("입력값을 확인해 주세요."))
                .andExpect(jsonPath("$.path").value("/api/v1/reservations"))
                .andExpect(jsonPath("$.fieldErrors[0].field").value("phone"))
                .andExpect(jsonPath("$.fieldErrors[0].rejectedValue").value("010-12"))
                .andExpect(jsonPath("$.fieldErrors[0].reason").value("휴대폰 번호는 010-0000-0000 형식으로 입력해 주세요."))
                .andExpect(jsonPath("$.fieldErrors[1].field").value("desiredAt"))
                .andExpect(jsonPath("$.fieldErrors[1].reason").value("희망 일시를 입력해 주세요."))
                .andExpect(jsonPath("$.fieldErrors.length()").value(2))
                .andExpect(jsonPath("$.timestamp").isNotEmpty())
                .andExpect(jsonPath("$.traceId").isNotEmpty())
                .andReturn();

        String headerTraceId = result.getResponse().getHeader("X-Trace-Id");
        assertThat(headerTraceId).matches("[0-9a-f]{8}");
        String responseBody = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(responseBody).contains("\"traceId\":\"" + headerTraceId + "\"");
        assertThat(responseBody).containsPattern("\"timestamp\":\"\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\+09:00\"");
    }

    @Test
    @DisplayName("POST 중복 예약 — 409 DUPLICATE_RESERVATION · 기존 예약번호 안내 · fieldErrors 빈 배열")
    void create_duplicate_returns409() throws Exception {
        given(reservationService.create(any())).willThrow(new ApiException(HttpStatus.CONFLICT, "DUPLICATE_RESERVATION",
                "같은 연락처·같은 시간에 이미 접수된 예약이 있습니다. (R-2026-1085)", List.of()));

        mockMvc.perform(post("/api/v1/reservations").contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.code").value("DUPLICATE_RESERVATION"))
                .andExpect(jsonPath("$.message").value("같은 연락처·같은 시간에 이미 접수된 예약이 있습니다. (R-2026-1085)"))
                .andExpect(jsonPath("$.fieldErrors").isArray())
                .andExpect(jsonPath("$.fieldErrors").isEmpty())
                .andExpect(jsonPath("$.traceId").isNotEmpty());
    }

    @Test
    @DisplayName("GET 없는 id — 404 RESERVATION_NOT_FOUND 봉투")
    void get_unknownId_returns404() throws Exception {
        given(reservationService.get(9999L)).willThrow(new ApiException(HttpStatus.NOT_FOUND, "RESERVATION_NOT_FOUND",
                "이미 삭제된 항목입니다. (id: 9999)", List.of()));

        mockMvc.perform(get("/api/v1/reservations/9999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.code").value("RESERVATION_NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("이미 삭제된 항목입니다. (id: 9999)"))
                .andExpect(jsonPath("$.path").value("/api/v1/reservations/9999"))
                .andExpect(jsonPath("$.traceId").isNotEmpty());
    }

    @Test
    @DisplayName("GET export — text/csv;charset=UTF-8 · UTF-8 BOM(EF BB BF) · Content-Disposition 파일명")
    void export_returnsCsvWithUtf8Bom() throws Exception {
        willAnswer(invocation -> {
            OutputStream out = invocation.getArgument(1);
            out.write("\uFEFF예약번호,유형,고객명\r\nR-2026-1042,방문예약,김민수\r\n".getBytes(StandardCharsets.UTF_8));
            return null;
        }).given(reservationService).exportCsv(any(), any());

        MvcResult started = mockMvc.perform(get("/api/v1/reservations/export").param("status", "DONE"))
                .andExpect(request().asyncStarted())
                .andReturn();
        MvcResult completed = mockMvc.perform(asyncDispatch(started))
                .andExpect(status().isOk())
                .andReturn();

        MockHttpServletResponse response = completed.getResponse();
        assertThat(response.getContentType()).isEqualTo("text/csv;charset=UTF-8");
        assertThat(response.getHeader("Content-Disposition"))
                .matches("attachment; filename=\"reservations_\\d{8}_\\d{4}\\.csv\"");

        byte[] bytes = response.getContentAsByteArray();
        assertThat(bytes.length).isGreaterThan(3);
        assertThat(bytes[0]).isEqualTo((byte) 0xEF);
        assertThat(bytes[1]).isEqualTo((byte) 0xBB);
        assertThat(bytes[2]).isEqualTo((byte) 0xBF);
        String csv = new String(bytes, 3, bytes.length - 3, StandardCharsets.UTF_8);
        assertThat(csv).startsWith("예약번호,유형,고객명\r\n");
        assertThat(csv).contains("R-2026-1042,방문예약,김민수");
    }

    @Test
    @DisplayName("GET 목록 — 200 PageReservationResponse 봉투 (content·page·size·totalElements·totalPages·first·last)")
    void list_returnsPageEnvelope() throws Exception {
        given(reservationService.list(any()))
                .willReturn(new PageResponse<>(List.of(sampleResponse()), 0, 10, 52L, 6, true, false));

        mockMvc.perform(get("/api/v1/reservations"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].reservationNo").value("R-2026-1094"))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(10))
                .andExpect(jsonPath("$.totalElements").value(52))
                .andExpect(jsonPath("$.totalPages").value(6))
                .andExpect(jsonPath("$.first").value(true))
                .andExpect(jsonPath("$.last").value(false));
    }

    @Test
    @DisplayName("GET 대시보드 — 200 DashboardSummary (totalCount·recent7DaysCount·confirmedCount·doneRate·byStatus)")
    void dashboard_returnsSummary() throws Exception {
        Map<String, Long> byStatus = new LinkedHashMap<>();
        byStatus.put("RECEIVED", 17L);
        byStatus.put("CONFIRMED", 15L);
        byStatus.put("DONE", 16L);
        byStatus.put("CANCELED", 4L);
        given(reservationService.summary()).willReturn(new DashboardSummaryResponse(52L, 14L, 15L, 33.3, byStatus));

        mockMvc.perform(get("/api/v1/dashboard/summary"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalCount").value(52))
                .andExpect(jsonPath("$.recent7DaysCount").value(14))
                .andExpect(jsonPath("$.confirmedCount").value(15))
                .andExpect(jsonPath("$.doneRate").value(33.3))
                .andExpect(jsonPath("$.byStatus.RECEIVED").value(17))
                .andExpect(jsonPath("$.byStatus.CONFIRMED").value(15))
                .andExpect(jsonPath("$.byStatus.DONE").value(16))
                .andExpect(jsonPath("$.byStatus.CANCELED").value(4));
    }

    @Test
    @DisplayName("GET health — 200 UP · v1.0 · time(ISO-8601) · X-Trace-Id")
    void health_returnsUp() throws Exception {
        mockMvc.perform(get("/api/v1/health"))
                .andExpect(status().isOk())
                .andExpect(header().exists("X-Trace-Id"))
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.version").value("v1.0"))
                .andExpect(jsonPath("$.time").isNotEmpty());
    }
}
