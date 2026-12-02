package com.example.flightbooking.repository;

import com.example.flightbooking.entity.FlightSeat;
import com.example.flightbooking.entity.SeatStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FlightSeatRepository extends JpaRepository<FlightSeat, UUID> {

    List<FlightSeat> findByFlightIdOrderBySeatNumberAsc(UUID flightId);

    List<FlightSeat> findByIdIn(List<UUID> ids);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from FlightSeat s where s.id = :id")
    Optional<FlightSeat> findByIdForUpdate(@Param("id") UUID id);

    // Khóa danh sách ghế theo thứ tự ID tăng dần để phòng tránh deadlock khi nhiều người đặt cùng lúc
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from FlightSeat s where s.id in :ids order by s.id asc")
    List<FlightSeat> findByIdInForUpdate(@Param("ids") List<UUID> ids);

    List<FlightSeat> findByStatusAndHeldUntilBefore(SeatStatus status, Instant time);

    @Query("select count(s) from FlightSeat s where s.flight.id = :flightId and s.status <> com.example.flightbooking.entity.SeatStatus.AVAILABLE")
    long countOccupiedSeatsByFlightId(@Param("flightId") UUID flightId);
    @Query("""
        select count(s) from FlightSeat s
        where s.flight.id = :flightId
        and (s.status = com.example.flightbooking.entity.SeatStatus.BOOKED
            or (s.status = com.example.flightbooking.entity.SeatStatus.HELD
                and s.heldUntil > :now
                and (:excludeUserId is null or s.heldBy <> :excludeUserId)))
        """)
    long countEffectiveOccupiedSeats(@Param("flightId") UUID flightId,
                                    @Param("now") Instant now,
                                    @Param("excludeUserId") String excludeUserId);
}