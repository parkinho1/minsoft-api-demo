package com.minsoft.demo.controller;

import com.minsoft.demo.dto.DashboardSummaryResponse;
import com.minsoft.demo.service.ReservationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 대시보드 집계 API — OpenAPI /api/v1/dashboard/summary (operationId: dashboardSummary).
 */
@RestController
@RequestMapping("/api/v1/dashboard")
@Tag(name = "대시보드", description = "집계 지표")
public class DashboardController {

    private final ReservationService reservationService;

    public DashboardController(ReservationService reservationService) {
        this.reservationService = reservationService;
    }

    @GetMapping("/summary")
    @Operation(operationId = "dashboardSummary", summary = "요약 지표")
    public DashboardSummaryResponse summary() {
        return reservationService.summary();
    }
}
