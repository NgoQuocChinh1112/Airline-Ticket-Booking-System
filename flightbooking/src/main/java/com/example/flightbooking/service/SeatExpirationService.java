package com.example.flightbooking.service;

import com.example.flightbooking.entity.*;
import com.example.flightbooking.repository.BookingRepository;
import com.example.flightbooking.repository.FlightRepository;
import com.example.flightbooking.repository.FlightSeatRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class SeatExpirationService {

    private static final Logger log = LoggerFactory.getLogger(SeatExpirationService.class);

    private final FlightSeatRepository flightSeatRepository;
    private final BookingRepository bookingRepository;
    private final FlightRepository flightRepository;
    private final RedisLockService redisLockService;
    private final CacheInvalidationService cacheInvalidationService;

    public SeatExpirationService(FlightSeatRepository flightSeatRepository,
                                 BookingRepository bookingRepository,
                                 FlightRepository flightRepository,
                                 RedisLockService redisLockService,
                                 CacheInvalidationService cacheInvalidationService) {
        this.flightSeatRepository = flightSeatRepository;
        this.bookingRepository = bookingRepository;
        this.flightRepository = flightRepository;
        this.redisLockService = redisLockService;
        this.cacheInvalidationService = cacheInvalidationService;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean releaseExpiredSeat(UUID seatId) {
        FlightSeat seat = flightSeatRepository.findByIdForUpdate(seatId).orElse(null);
        if (seat == null) {
            return false;
        }

        Instant now = Instant.now();
        if (seat.getStatus() != SeatStatus.HELD
                || seat.getHeldUntil() == null
                || !seat.getHeldUntil().isBefore(now)) {
            return false;
        }

        String ownerId = seat.getHeldBy();
        UUID flightId = seat.getFlight().getId();

        seat.setStatus(SeatStatus.AVAILABLE);
        seat.setHeldBy(null);
        seat.setHeldUntil(null);
        flightSeatRepository.save(seat);

        if (ownerId != null) {
            redisLockService.releaseSeatLock(flightId.toString(), seatId.toString(), ownerId);
        }

        // Chuyển các booking PENDING chứa ghế này sang EXPIRED và hoàn lại số ghế trống
        List<Booking> pendingBookings = bookingRepository.findPendingBookingsBySeatId(seatId);
        for (Booking booking : pendingBookings) {
            booking.setStatus(BookingStatus.EXPIRED);
            bookingRepository.save(booking);

            for (BookingSeat bs : booking.getSeats()) {
                FlightSeat otherSeat = bs.getFlightSeat();
                if (!otherSeat.getId().equals(seatId) && otherSeat.getStatus() == SeatStatus.HELD) {
                    String otherOwner = otherSeat.getHeldBy();
                    otherSeat.setStatus(SeatStatus.AVAILABLE);
                    otherSeat.setHeldBy(null);
                    otherSeat.setHeldUntil(null);
                    flightSeatRepository.save(otherSeat);
                    if (otherOwner != null) {
                        redisLockService.releaseSeatLock(flightId.toString(), otherSeat.getId().toString(), otherOwner);
                    }
                }
            }

            Flight flight = flightRepository.findByIdForUpdate(flightId).orElse(null);
            if (flight != null && flight.getAvailableSeats() != null) {
                int restored = Math.min(flight.getTotalSeats(), flight.getAvailableSeats() + booking.getSeats().size());
                flight.setAvailableSeats(restored);
                flightRepository.save(flight);
            }
        }

        // Xóa Cache sau khi giải phóng ghế hết hạn và xử lý các Booking liên quan.
        cacheInvalidationService.evictFlightReadCachesAfterCommit();
        log.info("Đã nhả ghế hết hạn {} (flight {})", seat.getSeatNumber(), flightId);
        return true;
    }
}