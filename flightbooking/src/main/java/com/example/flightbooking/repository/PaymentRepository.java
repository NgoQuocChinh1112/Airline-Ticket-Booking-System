package com.example.flightbooking.repository;

import com.example.flightbooking.entity.Payment;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface PaymentRepository extends JpaRepository<Payment, UUID> {

    Optional<Payment> findByBookingId(UUID bookingId);

    Optional<Payment> findByBookingGroupCode(String bookingGroupCode);

    Optional<Payment> findByPaymentCode(String paymentCode);

    /**
     * Dùng sau khi đã khóa Booking. Không JOIN FETCH Booking/User ở truy vấn này,
     * để phạm vi khóa của câu lệnh chỉ là hàng Payment.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Payment p where p.booking.id = :bookingId")
    Optional<Payment> findByBookingIdForUpdate(@Param("bookingId") UUID bookingId);

    /**
     * Dùng sau khi đã đọc paymentCode để tìm bookingId, rồi khóa Booking trước.
     * Truy vấn này chỉ khóa Payment, không khóa dây chuyền các bảng được JOIN.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Payment p where p.paymentCode = :paymentCode")
    Optional<Payment> findByPaymentCodeForUpdate(@Param("paymentCode") String paymentCode);
}