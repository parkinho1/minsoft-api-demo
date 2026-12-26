package com.minsoft.demo.repository;

import com.minsoft.demo.domain.Reservation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.Optional;

/**
 * 예약 저장소.
 * <ul>
 *   <li>동적 검색(검색어·상태·유형·기간)은 JPA Specification({@code JpaSpecificationExecutor})으로 조립한다.</li>
 *   <li>{@link #findByActiveSlot(String)} 은 유니크 인덱스(uk_reservation_active_slot)의 키로 중복 건을 찾는다.</li>
 * </ul>
 */
public interface ReservationRepository extends JpaRepository<Reservation, Long>, JpaSpecificationExecutor<Reservation> {

    Optional<Reservation> findByActiveSlot(String activeSlot);
}
