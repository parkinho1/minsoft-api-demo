package com.minsoft.demo.dto;

import java.util.List;

/**
 * 페이징 응답 — OpenAPI PageReservationResponse { content, page, size, totalElements, totalPages, first, last }.
 */
public record PageResponse<T>(
        List<T> content,
        int page,
        int size,
        long totalElements,
        int totalPages,
        boolean first,
        boolean last) {
}
