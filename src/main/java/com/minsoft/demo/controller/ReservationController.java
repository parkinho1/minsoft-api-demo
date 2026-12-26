package com.minsoft.demo.controller;

import com.minsoft.demo.dto.PageResponse;
import com.minsoft.demo.dto.ReservationQuery;
import com.minsoft.demo.dto.ReservationRequest;
import com.minsoft.demo.dto.ReservationResponse;
import com.minsoft.demo.dto.StatusUpdateRequest;
import com.minsoft.demo.service.ReservationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import java.net.URI;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/**
 * 예약 관리 API — OpenAPI 3.0.1 의 /api/v1/reservations 경로 6개·오퍼레이션 8개와 1:1.
 * <ul>
 *   <li>GET    /api/v1/reservations               목록 조회 (listReservations)</li>
 *   <li>POST   /api/v1/reservations               등록 201 + Location (createReservation)</li>
 *   <li>GET    /api/v1/reservations/export        CSV 내보내기 — UTF-8 BOM (exportReservations)</li>
 *   <li>GET    /api/v1/reservations/{id}          단건 조회 (getReservation)</li>
 *   <li>PUT    /api/v1/reservations/{id}          전체 수정 (updateReservation)</li>
 *   <li>DELETE /api/v1/reservations/{id}          삭제 204 (deleteReservation)</li>
 *   <li>PATCH  /api/v1/reservations/{id}/status   상태 변경 (changeStatus)</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/reservations")
@Tag(name = "예약 관리", description = "문의·예약 CRUD와 상태 변경, CSV 내보내기")
public class ReservationController {

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private static final DateTimeFormatter FILE_TIME = DateTimeFormatter.ofPattern("yyyyMMdd_HHmm");

    private final ReservationService reservationService;

    public ReservationController(ReservationService reservationService) {
        this.reservationService = reservationService;
    }

    @GetMapping
    @Operation(operationId = "listReservations", summary = "목록 조회")
    public PageResponse<ReservationResponse> list(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String type,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate createdFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate createdTo,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(defaultValue = ReservationQuery.SORT_CREATED_DESC) String sort) {
        ReservationQuery query = ReservationQuery.of(q, status, type, from, to, createdFrom, createdTo, page, size, sort);
        return reservationService.list(query);
    }

    @PostMapping
    @Operation(operationId = "createReservation", summary = "등록")
    public ResponseEntity<ReservationResponse> create(@Valid @RequestBody ReservationRequest request) {
        ReservationResponse created = reservationService.create(request);
        return ResponseEntity.created(URI.create("/api/v1/reservations/" + created.id())).body(created);
    }

    /**
     * 목록과 같은 필터를 적용한 전체 결과를 CSV 로 스트리밍한다.
     * 응답 본문은 UTF-8 BOM(EF BB BF)으로 시작하고 행 구분은 CRLF — 엑셀에서 한글이 깨지지 않는다.
     */
    @GetMapping("/export")
    @Operation(operationId = "exportReservations", summary = "CSV 내보내기")
    public ResponseEntity<StreamingResponseBody> export(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String type,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate createdFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate createdTo,
            @RequestParam(defaultValue = ReservationQuery.SORT_CREATED_DESC) String sort) {
        ReservationQuery query = ReservationQuery.of(q, status, type, from, to, createdFrom, createdTo, 0, 100, sort);
        StreamingResponseBody body = out -> reservationService.exportCsv(query, out);
        String filename = "reservations_" + LocalDateTime.now(KST).format(FILE_TIME) + ".csv";
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("text/csv;charset=UTF-8"))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .body(body);
    }

    @GetMapping("/{id}")
    @Operation(operationId = "getReservation", summary = "단건 조회")
    public ReservationResponse get(@PathVariable Long id) {
        return reservationService.get(id);
    }

    @PutMapping("/{id}")
    @Operation(operationId = "updateReservation", summary = "전체 수정")
    public ReservationResponse update(@PathVariable Long id, @Valid @RequestBody ReservationRequest request) {
        return reservationService.update(id, request);
    }

    @DeleteMapping("/{id}")
    @Operation(operationId = "deleteReservation", summary = "삭제")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        reservationService.delete(id);
        return ResponseEntity.status(HttpStatus.NO_CONTENT).build();
    }

    @PatchMapping("/{id}/status")
    @Operation(operationId = "changeStatus", summary = "상태 변경")
    public ReservationResponse changeStatus(@PathVariable Long id, @RequestBody StatusUpdateRequest request) {
        return reservationService.changeStatus(id, request == null ? null : request.getStatus());
    }
}
