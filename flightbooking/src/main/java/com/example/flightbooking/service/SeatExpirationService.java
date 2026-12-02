package com.example.flightbooking.service;

import com.example.flightbooking.entity.*;
import com.example.flightbooking.repository.BookingRepository;
import com.example.flightbooking.repository.FlightRepository;
import com.example.flightbooking.repository.FlightSeatRepository;
import com.example.flightbooking.repository.PaymentRepository;
import com.example.flightbooking.repository.TransactionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;
import java.util.*;

@Service
public class SeatExpirationService {

    private static final Logger log = LoggerFactory.getLogger(SeatExpirationService.class);

    private final FlightSeatRepository flightSeatRepository;
    private final BookingRepository bookingRepository;
    private final FlightRepository flightRepository;
    private final PaymentRepository paymentRepository;
    private final TransactionRepository transactionRepository;
    private final RedisLockService redisLockService;

    public SeatExpirationService(FlightSeatRepository flightSeatRepository,
                                 BookingRepository bookingRepository,
                                 FlightRepository flightRepository,
                                 PaymentRepository paymentRepository,
                                 TransactionRepository transactionRepository,
                                 RedisLockService redisLockService) {
        this.flightSeatRepository = flightSeatRepository;
        this.bookingRepository = bookingRepository;
        this.flightRepository = flightRepository;
        this.paymentRepository = paymentRepository;
        this.transactionRepository = transactionRepository;
        this.redisLockService = redisLockService;
    }

    /**
     * Hết hạn giữ ghế theo cùng thứ tự khóa với luồng thanh toán:
     * Booking -> Payment -> Flight -> FlightSeat.
     * Đọc seat ban đầu chỉ để xác định flightId; không giữ khóa Seat ở bước này.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean releaseExpiredSeat(UUID seatId) {
        FlightSeat seatSnapshot = flightSeatRepository.findById(seatId).orElse(null);
        if (seatSnapshot == null) {
            return false;
        }

        UUID flightId = seatSnapshot.getFlight().getId();

        // Lấy danh sách ứng viên bằng truy vấn không khóa, sau đó khóa từng Booking theo ID tăng dần.
        List<UUID> candidateBookingIds = bookingRepository.findPendingBookingsBySeatId(seatId).stream()
                .map(Booking::getId)
                .distinct()
                .sorted()
                .toList();

        List<Booking> lockedBookings = new ArrayList<>();
        for (UUID bookingId : candidateBookingIds) {
            bookingRepository.findByIdForUpdate(bookingId)
                    .filter(booking -> booking.getStatus() == BookingStatus.PENDING)
                    .ifPresent(lockedBookings::add);
        }

        // Giữ Payment lock sau Booking lock, trước khi khóa Flight/FlightSeat.
        Map<UUID, Payment> paymentsByBookingId = new LinkedHashMap<>();
        for (Booking booking : lockedBookings) {
            paymentRepository.findByBookingIdForUpdate(booking.getId())
                    .ifPresent(payment -> paymentsByBookingId.put(booking.getId(), payment));
        }

        Flight flight = flightRepository.findByIdForUpdate(flightId).orElse(null);

        Set<UUID> allSeatIds = new TreeSet<>();
        allSeatIds.add(seatId);
        for (Booking booking : lockedBookings) {
            for (BookingSeat bookingSeat : booking.getSeats()) {
                allSeatIds.add(bookingSeat.getFlightSeat().getId());
            }
        }

        List<UUID> orderedSeatIds = new ArrayList<>(allSeatIds);
        List<FlightSeat> lockedSeats = flightSeatRepository.findByIdInForUpdate(orderedSeatIds);
        Map<UUID, FlightSeat> seatsById = new HashMap<>();
        for (FlightSeat seat : lockedSeats) {
            seatsById.put(seat.getId(), seat);
        }

        FlightSeat targetSeat = seatsById.get(seatId);
        Instant now = Instant.now();
        if (targetSeat == null
                || targetSeat.getStatus() != SeatStatus.HELD
                || targetSeat.getHeldUntil() == null
                || !targetSeat.getHeldUntil().isBefore(now)) {
            return false;
        }

        int restoredSeats = 0;
        Map<UUID, String> redisLocksToRelease = new LinkedHashMap<>();
        Set<UUID> seatsReleasedByBooking = new HashSet<>();

        for (Booking booking : lockedBookings) {
            if (booking.getStatus() != BookingStatus.PENDING) {
                continue;
            }

            String ownerId = booking.getUser().getId().toString();
            booking.setStatus(BookingStatus.EXPIRED);
            bookingRepository.save(booking);

            for (BookingSeat bookingSeat : booking.getSeats()) {
                UUID linkedSeatId = bookingSeat.getFlightSeat().getId();
                FlightSeat linkedSeat = seatsById.get(linkedSeatId);
                if (linkedSeat == null) {
                    continue;
                }

                if (linkedSeat.getStatus() == SeatStatus.HELD
                        && ownerId.equals(linkedSeat.getHeldBy())) {
                    linkedSeat.setStatus(SeatStatus.AVAILABLE);
                    linkedSeat.setHeldBy(null);
                    linkedSeat.setHeldUntil(null);
                    restoredSeats++;
                    seatsReleasedByBooking.add(linkedSeatId);
                    redisLocksToRelease.put(linkedSeatId, ownerId);
                }
            }

            Payment payment = paymentsByBookingId.get(booking.getId());
            if (payment != null) {
                if (payment.getStatus() == PaymentStatus.PENDING) {
                    payment.setStatus(PaymentStatus.EXPIRED);
                    paymentRepository.save(payment);
                } else if (payment.getStatus() == PaymentStatus.PAID) {
                    // Phòng trường hợp dữ liệu cũ/luồng ngoài đã thu tiền nhưng Booking vẫn PENDING.
                    payment.setStatus(PaymentStatus.REFUND_REQUIRED);
                    paymentRepository.save(payment);

                    Transaction refundTxn = new Transaction();
                    refundTxn.setBooking(booking);
                    refundTxn.setAmount(payment.getAmount());
                    refundTxn.setPaymentMethod(payment.getProvider());
                    refundTxn.setStatus(TransactionStatus.REFUND);
                    refundTxn.setGatewayTxnId(payment.getGatewayTransactionId());
                    refundTxn.setRawLog("REFUND_REQUIRED: Booking hết hạn sau khi Payment đã PAID");
                    transactionRepository.save(refundTxn);
                }
            }
        }

        // Nếu seat không còn thuộc một Booking PENDING (booking đã bị hủy/đổi trạng thái),
        // vẫn nhả riêng ghế hết hạn để tránh giữ ghế mồ côi.
        if (!seatsReleasedByBooking.contains(seatId)
                && targetSeat.getStatus() == SeatStatus.HELD
                && targetSeat.getHeldUntil() != null
                && targetSeat.getHeldUntil().isBefore(now)) {
            String ownerId = targetSeat.getHeldBy();
            targetSeat.setStatus(SeatStatus.AVAILABLE);
            targetSeat.setHeldBy(null);
            targetSeat.setHeldUntil(null);
            restoredSeats++;
            if (ownerId != null) {
                redisLocksToRelease.put(seatId, ownerId);
            }
        }

        flightSeatRepository.saveAll(lockedSeats);
        if (flight != null && flight.getAvailableSeats() != null && restoredSeats > 0) {
            int restored = Math.min(flight.getTotalSeats(), flight.getAvailableSeats() + restoredSeats);
            flight.setAvailableSeats(restored);
            flightRepository.save(flight);
        }

        releaseRedisLocksAfterCommit(flightId, redisLocksToRelease);
        log.info("Đã nhả ghế hết hạn {} (flight {})", targetSeat.getSeatNumber(), flightId);
        return true;
    }

    private void releaseRedisLocksAfterCommit(UUID flightId, Map<UUID, String> seatOwners) {
        if (seatOwners == null || seatOwners.isEmpty()) {
            return;
        }

        Map<UUID, String> locks = new LinkedHashMap<>(seatOwners);
        Runnable release = () -> locks.forEach((seatId, ownerId) -> {
            try {
                redisLockService.releaseSeatLock(flightId.toString(), seatId.toString(), ownerId);
            } catch (RuntimeException ex) {
                log.warn("Không thể nhả Redis lock cho seat {} sau commit: {}", seatId, ex.getMessage());
            }
        });

        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            release.run();
            return;
        }

        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                release.run();
            }
        });
    }
}
