package com.example.flightbooking.controller;

import com.example.flightbooking.dto.CalendarPriceDto;
import com.example.flightbooking.dto.FlightSearchResult;
import com.example.flightbooking.entity.Airport;
import com.example.flightbooking.entity.Flight;
import com.example.flightbooking.repository.AirportRepository;
import com.example.flightbooking.service.FlightService;
import org.springframework.data.domain.Sort;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/flights")
public class FlightController {

    private final FlightService flightService;
    private final AirportRepository airportRepository;

    public FlightController(FlightService flightService, AirportRepository airportRepository) {
        this.flightService = flightService;
        this.airportRepository = airportRepository;
    }

    @GetMapping("/airports")
    public List<Airport> getAirports() {
        return airportRepository.findAll(Sort.by(Sort.Direction.ASC, "code"));
    }

    @GetMapping("/search")
    public List<FlightSearchResult> search(
            @RequestParam String sourceAirportCode,
            @RequestParam String destAirportCode,
            @RequestParam String departureDate,
            @RequestParam(defaultValue = "1") int passengers,
            @RequestParam(required = false) String cabinClass,
            @RequestParam(required = false) String sortBy) {
        return flightService.search(sourceAirportCode, destAirportCode, departureDate, passengers, cabinClass, sortBy);
    }

    @GetMapping("/calendar-prices")
    public List<CalendarPriceDto> getCalendarPrices(
            @RequestParam String sourceAirportCode,
            @RequestParam String destAirportCode,
            @RequestParam String date,
            @RequestParam(defaultValue = "1") int passengers,
            @RequestParam(required = false) String cabinClass) {
        return flightService.getCalendarLowestPrices(sourceAirportCode, destAirportCode, date, passengers, cabinClass);
    }

    @GetMapping("/{id}")
    public Flight getById(@PathVariable String id) {
        return flightService.getById(UUID.fromString(id));
    }
}