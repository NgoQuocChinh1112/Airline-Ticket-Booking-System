package com.example.flightbooking.repository;

import com.example.flightbooking.entity.Booking;
import com.example.flightbooking.entity.BookingStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface BookingRepository extends JpaRepository<Booking, UUID> {

    /**
     * Khóa pessimistic-write Booking. Đây phải là khóa đầu tiên trong các luồng
     * cần cập nhật đồng thời Booking và Payment.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from Booking b where b.id = :id")
    Optional<Booking> findByIdForUpdate(@Param("id") UUID id);

    List<Booking> findByUserIdOrderByCreatedAtDesc(UUID userId);

    List<Booking> findAllByOrderByCreatedAtDesc();

    Optional<Booking> findByPnrCodeIgnoreCase(String pnrCode);

    List<Booking> findByBookingGroupCodeOrderByCreatedAtAsc(String bookingGroupCode);

    boolean existsByFlightIdAndStatusIn(UUID flightId, List<BookingStatus> statuses);

    @Query("""
            select distinct b from Booking b
            join b.seats bs
            where b.status = com.example.flightbooking.entity.BookingStatus.PENDING
              and bs.flightSeat.id = :seatId
            """)
    List<Booking> findPendingBookingsBySeatId(@Param("seatId") UUID seatId);
}
