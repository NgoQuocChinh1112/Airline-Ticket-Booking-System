package com.example.flightbooking.service;

import com.example.flightbooking.entity.Flight;
import com.example.flightbooking.entity.FlightPricingRule;
import com.example.flightbooking.entity.FlightSeat;
import com.example.flightbooking.exception.ApiException;
import com.example.flightbooking.repository.FlightRepository;
import com.example.flightbooking.repository.FlightSeatRepository;
import com.example.flightbooking.repository.PricingRepository;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

@Service
public class PricingService {

    private final FlightRepository flightRepository;
    private final FlightSeatRepository flightSeatRepository;
    private final PricingRepository pricingRuleRepository;

    public PricingService(FlightRepository flightRepository,
                          FlightSeatRepository flightSeatRepository,
                          PricingRepository pricingRuleRepository) {
        this.flightRepository = flightRepository;
        this.flightSeatRepository = flightSeatRepository;
        this.pricingRuleRepository = pricingRuleRepository;
    }

    public BigDecimal calculateMultiplier(UUID flightId) {
        Flight flight = flightRepository.findById(flightId)
                .orElseThrow(() -> ApiException.notFound("Không tìm thấy chuyến bay"));

        long totalSeats = flight.getTotalSeats() != null ? flight.getTotalSeats() : 60;
        long occupiedSeats = flightSeatRepository.countOccupiedSeatsByFlightId(flightId);
        double occupancyRate = totalSeats > 0 ? (double) occupiedSeats / totalSeats : 0.0;

        long daysUntilDeparture = ChronoUnit.DAYS.between(Instant.now(), flight.getDepartureTime());

        List<FlightPricingRule> rules = pricingRuleRepository.findByFlightId(flightId);

        BigDecimal maxMultiplier = BigDecimal.ONE;
        for (FlightPricingRule rule : rules) {
            boolean matchOccupancy = rule.getOccupancyPercentage() == null
                    || occupancyRate >= rule.getOccupancyPercentage();
            boolean matchDays = rule.getDaysBeforeDeparture() == null
                    || daysUntilDeparture <= rule.getDaysBeforeDeparture();

            if (matchOccupancy && matchDays) {
                if (rule.getPriceMultiplier().compareTo(maxMultiplier) > 0) {
                    maxMultiplier = rule.getPriceMultiplier();
                }
            }
        }
        return maxMultiplier;
    }

    public BigDecimal calculateCurrentPrice(UUID flightId) {
        List<FlightSeat> seats = flightSeatRepository.findByFlightIdOrderBySeatNumberAsc(flightId);

        BigDecimal minSeatPrice = seats.stream()
                .map(FlightSeat::getPrice)
                .filter(price -> price != null)
                .min(BigDecimal::compareTo)
                .orElse(new BigDecimal("1200000"));

        BigDecimal multiplier = calculateMultiplier(flightId);
        return minSeatPrice.multiply(multiplier).setScale(0, RoundingMode.HALF_UP);
    }

    public BigDecimal calculateSeatPrice(FlightSeat seat) {
        BigDecimal multiplier = calculateMultiplier(seat.getFlight().getId());
        return seat.getPrice().multiply(multiplier).setScale(0, RoundingMode.HALF_UP);
    }
}