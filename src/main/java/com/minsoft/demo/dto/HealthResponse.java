package com.minsoft.demo.dto;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.OffsetDateTime;

/**
 * GET /api/v1/health 응답 { status, version, time }.
 */
public record HealthResponse(
        String status,
        String version,
        @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ssXXX") OffsetDateTime time) {
}
