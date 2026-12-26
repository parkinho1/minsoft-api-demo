package com.minsoft.demo.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.minsoft.demo.domain.Reservation;

import java.time.OffsetDateTime;
import java.time.ZoneId;

/**
 * 예약 응답 — OpenAPI ReservationResponse 와 1:1 (15개 필드, 순서 동일).
 */
public record ReservationResponse(
        Long id,
        String reservationNo,
        String type,
        String typeLabel,
        String customerName,
        String phone,
        String title,
        @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ssXXX") OffsetDateTime desiredAt,
        String status,
        String statusLabel,
        String assignee,
        long amount,
        String memo,
        @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ssXXX") OffsetDateTime createdAt,
        @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ssXXX") OffsetDateTime updatedAt) {

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    public static ReservationResponse from(Reservation r) {
        return new ReservationResponse(
                r.getId(),
                r.getReservationNo(),
                r.getType().name(),
                r.getType().getLabel(),
                r.getCustomerName(),
                r.getPhone(),
                r.getTitle(),
                kst(r.getDesiredAt()),
                r.getStatus().name(),
                r.getStatus().getLabel(),
                r.getAssignee() == null ? "" : r.getAssignee(),
                r.getAmount(),
                r.getMemo() == null ? "" : r.getMemo(),
                kst(r.getCreatedAt()),
                kst(r.getUpdatedAt()));
    }

    private static OffsetDateTime kst(OffsetDateTime value) {
        return value == null ? null : value.atZoneSameInstant(KST).toOffsetDateTime();
    }
}
