package com.example.flightbooking.service;

import com.example.flightbooking.entity.FlightSeat;
import com.example.flightbooking.entity.SeatStatus;
import com.example.flightbooking.repository.FlightSeatRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;

@Component
public class SeatReleaseScheduler {

    private static final Logger log = LoggerFactory.getLogger(SeatReleaseScheduler.class);

    private final FlightSeatRepository flightSeatRepository;
    private final SeatExpirationService seatExpirationService;

    public SeatReleaseScheduler(FlightSeatRepository flightSeatRepository,
                                SeatExpirationService seatExpirationService) {
        this.flightSeatRepository = flightSeatRepository;
        this.seatExpirationService = seatExpirationService;
    }

    @Scheduled(fixedDelay = 30_000)
    public void releaseExpiredSeats() {
        List<FlightSeat> expiredSeats = flightSeatRepository
                .findByStatusAndHeldUntilBefore(SeatStatus.HELD, Instant.now());

        for (FlightSeat seat : expiredSeats) {
            try {
                seatExpirationService.releaseExpiredSeat(seat.getId());
            } catch (Exception ex) {
                log.warn("Bỏ qua ghế {} do đang có giao dịch khác xử lý: {}", seat.getId(), ex.getMessage());
            }
        }
    }
}