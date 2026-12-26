package com.minsoft.demo.dto;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * 모든 오류 응답의 공통 봉투 — OpenAPI ApiError 와 1:1
 * { timestamp, status, code, message, path, traceId, fieldErrors }.
 */
public record ErrorResponse(
        String timestamp,
        int status,
        String code,
        String message,
        String path,
        String traceId,
        List<FieldErrorItem> fieldErrors) {

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private static final DateTimeFormatter ISO_SECONDS = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssXXX");

    public static ErrorResponse of(int status, String code, String message, String path,
                                   List<FieldErrorItem> fieldErrors, String traceId) {
        return new ErrorResponse(
                OffsetDateTime.now(KST).truncatedTo(ChronoUnit.SECONDS).format(ISO_SECONDS),
                status,
                code,
                message,
                path,
                traceId,
                fieldErrors == null ? List.of() : List.copyOf(fieldErrors));
    }
}
