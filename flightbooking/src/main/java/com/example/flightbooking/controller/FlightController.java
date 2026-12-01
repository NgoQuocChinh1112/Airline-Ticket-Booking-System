package com.example.flightbooking.controller;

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
            @RequestParam(required = false) String sortBy) {
        return flightService.search(sourceAirportCode, destAirportCode, departureDate, sortBy);
    }

    @GetMapping("/{id}")
    public Flight getById(@PathVariable String id) {
        return flightService.getById(UUID.fromString(id));
    }
}