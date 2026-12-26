package com.minsoft.demo.controller;

import com.minsoft.demo.dto.HealthResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;

/**
 * 상태 확인 API — OpenAPI /api/v1/health (operationId: health).
 */
@RestController
@RequestMapping("/api/v1")
@Tag(name = "시스템", description = "상태 확인")
public class HealthController {

    static final String VERSION = "v1.0";
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    @GetMapping("/health")
    @Operation(operationId = "health", summary = "상태 확인")
    public HealthResponse health() {
        return new HealthResponse("UP", VERSION, OffsetDateTime.now(KST).truncatedTo(ChronoUnit.SECONDS));
    }
}
