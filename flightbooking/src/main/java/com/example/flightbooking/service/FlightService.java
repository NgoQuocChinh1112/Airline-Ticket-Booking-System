package com.example.flightbooking.service;

import com.example.flightbooking.dto.CalendarPriceDto;
import com.example.flightbooking.dto.FlightSearchResult;
import com.example.flightbooking.entity.Airport;
import com.example.flightbooking.entity.Flight;
import com.example.flightbooking.entity.FlightOperationalStatus;
import com.example.flightbooking.entity.FlightSeat;
import com.example.flightbooking.entity.SeatStatus;
import com.example.flightbooking.exception.ApiException;
import com.example.flightbooking.repository.AirportRepository;
import com.example.flightbooking.repository.FlightRepository;
import com.example.flightbooking.repository.FlightSeatRepository;

import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class FlightService {

    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private final FlightRepository flightRepository;
    private final AirportRepository airportRepository;
    private final FlightSeatRepository flightSeatRepository;
    private final PricingService pricingService;

    public FlightService(FlightRepository flightRepository,
                         AirportRepository airportRepository,
                         FlightSeatRepository flightSeatRepository,
                         PricingService pricingService) {
        this.flightRepository = flightRepository;
        this.airportRepository = airportRepository;
        this.flightSeatRepository = flightSeatRepository;
        this.pricingService = pricingService;
    }

    @Cacheable(cacheNames = "flight-search")
    public List<FlightSearchResult> search(String sourceCode,
                                           String destCode,
                                           String departureDate,
                                           int passengers,
                                           String cabinClass,
                                           String sortBy) {
        Airport source = airportRepository.findByCode(sourceCode.trim().toUpperCase())
                .orElseThrow(() -> ApiException.notFound("Không tìm thấy sân bay đi: " + sourceCode));
        Airport dest = airportRepository.findByCode(destCode.trim().toUpperCase())
                .orElseThrow(() -> ApiException.notFound("Không tìm thấy sân bay đến: " + destCode));

        LocalDate date = LocalDate.parse(departureDate.trim());
        Instant dayStart = date.atStartOfDay(VN_ZONE).toInstant();
        Instant dayEnd = date.plusDays(1).atStartOfDay(VN_ZONE).toInstant();

        List<Flight> flights = flightRepository
                .findBySourceAirportIdAndDestAirportIdAndDepartureTimeBetweenOrderByDepartureTimeAsc(
                        source.getId(), dest.getId(), dayStart, dayEnd);

        Instant now = Instant.now();
        int requiredSeats = Math.max(1, passengers);

        List<FlightSearchResult> results = flights.stream()
                .filter(f -> f.getOperationalStatus() != FlightOperationalStatus.CANCELLED
                          && f.getOperationalStatus() != FlightOperationalStatus.DEPARTED)
                .filter(f -> f.getDepartureTime().isAfter(now))
                .map(f -> {
                    List<FlightSeat> seats = flightSeatRepository.findByFlightIdOrderBySeatNumberAsc(f.getId());
                    List<FlightSeat> availableInCabin = seats.stream()
                            .filter(s -> isSeatAvailable(s, now))
                            .filter(s -> cabinClass == null || cabinClass.isBlank()
                                    || s.getSeatClass().equalsIgnoreCase(cabinClass))
                            .toList();

                    if (availableInCabin.size() < requiredSeats) {
                        return null;
                    }

                    BigDecimal multiplier = pricingService.calculateMultiplier(f.getId());
                    BigDecimal lowestCabinPrice = availableInCabin.stream()
                            .map(FlightSeat::getPrice)
                            .min(BigDecimal::compareTo)
                            .orElse(new BigDecimal("1200000"))
                            .multiply(multiplier)
                            .setScale(0, RoundingMode.HALF_UP);

                    return new FlightSearchResult(f, lowestCabinPrice, availableInCabin.size());
                })
                .filter(Objects::nonNull)
                .collect(Collectors.toList());

        if ("price".equalsIgnoreCase(sortBy)) {
            results.sort(Comparator.comparing(FlightSearchResult::getPrice));
        } else if ("duration".equalsIgnoreCase(sortBy)) {
            results.sort(Comparator.comparingLong(f ->
                    Duration.between(f.getDepartureTime(), f.getArrivalTime()).toMinutes()));
        }

        return results;
    }

    @Cacheable(cacheNames = "calendar-prices")
    public List<CalendarPriceDto> getCalendarLowestPrices(String sourceCode,
                                                          String destCode,
                                                          String centerDateStr,
                                                          int passengers,
                                                          String cabinClass) {
        if (sourceCode.equalsIgnoreCase(destCode)) {
            return List.of();
        }
        LocalDate center = LocalDate.parse(centerDateStr.trim());
        LocalDate today = LocalDate.now(VN_ZONE);
        LocalDate start = center.minusDays(2).isBefore(today) ? today : center.minusDays(2);

        List<CalendarPriceDto> calendar = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            LocalDate targetDate = start.plusDays(i);
            List<FlightSearchResult> dayFlights = search(
                    sourceCode, destCode, targetDate.toString(), passengers, cabinClass, "price"
            );

            calendar.add(new CalendarPriceDto(
                    targetDate.toString(),
                    dayFlights.size(),
                    dayFlights.isEmpty() ? null : dayFlights.get(0).getPrice()
            ));
        }
        return calendar;
    }

    private boolean isSeatAvailable(FlightSeat s, Instant now) {
        if (s.getStatus() == SeatStatus.AVAILABLE) return true;
        return s.getStatus() == SeatStatus.HELD
                && s.getHeldUntil() != null
                && s.getHeldUntil().isBefore(now);
    }

    public Flight getById(UUID flightId) {
        return flightRepository.findById(flightId)
                .orElseThrow(() -> ApiException.notFound("Không tìm thấy chuyến bay"));
    }
}