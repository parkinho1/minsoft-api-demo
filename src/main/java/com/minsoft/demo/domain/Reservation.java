package com.minsoft.demo.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.OffsetDateTime;
import java.time.ZoneId;

/**
 * 문의·예약 한 건.
 *
 * <p>동시성 안전 장치 두 가지:
 * <ul>
 *   <li>{@code activeSlot} — 취소가 아닌 행만 "연락처 숫자|희망일시(KST 분)" 값을 갖고, DB 유니크 인덱스(uk_reservation_active_slot)로
 *       같은 연락처·같은 분의 중복 접수를 막는다. 취소(CANCELED) 행은 NULL 이라 제약을 받지 않는다.</li>
 *   <li>{@code @Version} — 같은 행을 두 요청이 동시에 수정하면 낙관적 락이 먼저 하나를 실패시켜 409 로 변환된다.</li>
 * </ul>
 */
@Entity
@Table(name = "reservation")
@Getter
@Setter
@NoArgsConstructor
public class Reservation {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "reservation_seq_gen")
    @SequenceGenerator(name = "reservation_seq_gen", sequenceName = "reservation_seq", allocationSize = 1)
    private Long id;

    @Column(name = "reservation_no", nullable = false, unique = true, length = 20)
    private String reservationNo;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = 20)
    private ReservationType type;

    @Column(name = "customer_name", nullable = false, length = 30)
    private String customerName;

    @Column(name = "phone", nullable = false, length = 20)
    private String phone;

    /** 숫자만 남긴 연락처 (중복 판정·숫자 검색용) */
    @Column(name = "phone_digits", nullable = false, length = 11)
    private String phoneDigits;

    @Column(name = "title", nullable = false, length = 80)
    private String title;

    @Column(name = "desired_at", nullable = false)
    private OffsetDateTime desiredAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private ReservationStatus status;

    @Column(name = "assignee", length = 20)
    private String assignee;

    @Column(name = "amount", nullable = false)
    private long amount;

    @Column(name = "memo", length = 300)
    private String memo;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    /** 취소가 아닌 행만 값이 있다: "{phoneDigits}|{KST yyyyMMddHHmm}" — DB 유니크 인덱스로 동시성 중복을 막는다. */
    @Column(name = "active_slot", unique = true, length = 32)
    private String activeSlot;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    /**
     * 등록 직전에 시퀀스 id 로 예약번호(R-{연도}-{id})를 만든다.
     * INSERT 문이 이 콜백 이후 상태로 만들어지므로 reservation_no 의 NOT NULL 도 만족한다.
     */
    @PrePersist
    void assignReservationNo() {
        if (this.reservationNo == null && this.id != null) {
            ZoneId kst = ZoneId.of("Asia/Seoul");
            OffsetDateTime base = this.createdAt != null ? this.createdAt : OffsetDateTime.now(kst);
            this.reservationNo = "R-" + base.atZoneSameInstant(kst).getYear() + "-" + this.id;
        }
    }
}
