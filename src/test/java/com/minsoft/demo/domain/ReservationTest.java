package com.minsoft.demo.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 엔티티 단위 테스트 — @PrePersist 예약번호 생성 규칙.
 */
class ReservationTest {

    @Test
    @DisplayName("@PrePersist — 시퀀스 id 와 등록 연도(KST)로 R-{연도}-{id} 를 채운다")
    void prePersist_assignsReservationNo() {
        Reservation r = new Reservation();
        r.setId(1094L);
        r.setCreatedAt(OffsetDateTime.of(2026, 12, 26, 23, 59, 0, 0, ZoneOffset.ofHours(9)));

        r.assignReservationNo();

        assertThat(r.getReservationNo()).isEqualTo("R-2026-1094");
    }

    @Test
    @DisplayName("@PrePersist — UTC 표기 시각은 KST 로 바꿔 연도를 정하고, 이미 번호가 있으면 덮어쓰지 않는다")
    void prePersist_usesKstYear_andKeepsExistingNumber() {
        Reservation r = new Reservation();
        r.setId(1095L);
        r.setCreatedAt(OffsetDateTime.of(2026, 12, 31, 15, 30, 0, 0, ZoneOffset.UTC)); // KST 2027-01-01 00:30

        r.assignReservationNo();
        assertThat(r.getReservationNo()).isEqualTo("R-2027-1095");

        r.assignReservationNo();
        assertThat(r.getReservationNo()).isEqualTo("R-2027-1095");
    }
}
