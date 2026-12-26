package com.minsoft.demo.dto;

import java.util.Map;

/**
 * GET /api/v1/dashboard/summary 응답 — OpenAPI DashboardSummary 와 1:1.
 *
 * @param totalCount        전체 건수
 * @param recent7DaysCount  데이터의 최신 등록일을 기준일로 한 최근 7일 신규 건수
 * @param confirmedCount    확정(CONFIRMED) 건수
 * @param doneRate          완료 ÷ (전체 − 취소) × 100, 소수 첫째 자리 반올림
 * @param byStatus          상태별 분포 (RECEIVED · CONFIRMED · DONE · CANCELED)
 */
public record DashboardSummaryResponse(
        long totalCount,
        long recent7DaysCount,
        long confirmedCount,
        double doneRate,
        Map<String, Long> byStatus) {
}
