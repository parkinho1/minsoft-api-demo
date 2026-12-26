package com.minsoft.demo.dto;

import lombok.Getter;
import lombok.Setter;

/**
 * PATCH /api/v1/reservations/{id}/status 요청 본문 — OpenAPI StatusUpdateRequest { status }.
 * 허용 값(RECEIVED · CONFIRMED · DONE · CANCELED) 검증은 서비스에서 400 INVALID_PARAMETER 로 처리한다.
 */
@Getter
@Setter
public class StatusUpdateRequest {

    private String status;
}
