package com.minsoft.demo.domain;

/**
 * 예약 상태. OpenAPI ReservationStatus enum 과 1:1 (RECEIVED · CONFIRMED · DONE · CANCELED).
 */
public enum ReservationStatus {
    RECEIVED("접수"),
    CONFIRMED("확정"),
    DONE("완료"),
    CANCELED("취소");

    private final String label;

    ReservationStatus(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
