
package com.example.flightbooking.service;

import com.example.flightbooking.entity.Airport;
import com.example.flightbooking.repository.AirportRepository;

import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class AirportService {

    private final AirportRepository airportRepository;

    public AirportService(AirportRepository airportRepository) {
        this.airportRepository = airportRepository;
    }

    @Cacheable(
            cacheNames = "airport-list",
            key = "'all'"
    )
    public List<Airport> getAllAirports() {
        return airportRepository.findAll(
                Sort.by(Sort.Direction.ASC, "code")
        );
    }
}
