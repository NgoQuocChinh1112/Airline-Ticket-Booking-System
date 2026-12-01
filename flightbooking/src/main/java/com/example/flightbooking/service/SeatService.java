package com.example.flightbooking.service;

import com.example.flightbooking.dto.SeatDto;
import com.example.flightbooking.entity.FlightSeat;
import com.example.flightbooking.entity.SeatStatus;
import com.example.flightbooking.repository.FlightSeatRepository;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class SeatService {

    private final FlightSeatRepository flightSeatRepository;
    private final PricingService pricingService;

    public SeatService(FlightSeatRepository flightSeatRepository, PricingService pricingService) {
        this.flightSeatRepository = flightSeatRepository;
        this.pricingService = pricingService;
    }

    public List<SeatDto> getSeatMap(UUID flightId) {
        List<FlightSeat> seats = flightSeatRepository.findByFlightIdOrderBySeatNumberAsc(flightId);
        BigDecimal multiplier = pricingService.calculateMultiplier(flightId);
        Instant now = Instant.now();

        return seats.stream().map(s -> {
            boolean expiredHold = s.getStatus() == SeatStatus.HELD
                    && s.getHeldUntil() != null
                    && s.getHeldUntil().isBefore(now);

            String displayStatus = expiredHold ? "AVAILABLE" : s.getStatus().name();
            BigDecimal dynamicSeatPrice = s.getPrice().multiply(multiplier).setScale(0, RoundingMode.HALF_UP);

            return new SeatDto(
                    s.getId().toString(),
                    s.getSeatNumber(),
                    displayStatus,
                    s.getSeatClass(),
                    dynamicSeatPrice,
                    s.getHandBaggage(),
                    s.getCheckedBaggage(),
                    s.isAllowDateChange(),
                    s.isAllowRefund(),
                    s.getFareNote()
            );
        }).collect(Collectors.toList());
    }
}