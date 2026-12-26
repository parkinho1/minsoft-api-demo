package com.minsoft.demo.domain;

/**
 * 문의 유형. OpenAPI ReservationType enum 과 1:1 (INQUIRY · RESERVATION · AS).
 */
public enum ReservationType {
    INQUIRY("문의"),
    RESERVATION("방문예약"),
    AS("A/S요청");

    private final String label;

    ReservationType(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
