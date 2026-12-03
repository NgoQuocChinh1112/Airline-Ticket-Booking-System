package com.example.flightbooking.dto;

import com.example.flightbooking.entity.Flight;
import com.example.flightbooking.entity.FlightOperationalStatus;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.time.Instant;

public class FlightSearchResult {

    private String id;
    private String flightNumber;
    private String airlineName;
    private String sourceCode;
    private String sourceCity;
    private String destCode;
    private String destCity;
    private String aircraft;
    private Instant departureTime;
    private Instant arrivalTime;
    private BigDecimal price;
    private long availableSeats;
    private int totalSeats;
    private FlightOperationalStatus operationalStatus;

    // Constructor dùng khi tạo kết quả tìm kiếm từ Flight.
    public FlightSearchResult(
            Flight flight,
            BigDecimal dynamicPrice,
            long availableSeats) {

        this.id = flight.getId().toString();
        this.flightNumber = flight.getFlightNumber();
        this.airlineName = flight.getAirlineName();
        this.sourceCode = flight.getSourceAirport().getCode();
        this.sourceCity = flight.getSourceAirport().getCity();
        this.destCode = flight.getDestAirport().getCode();
        this.destCity = flight.getDestAirport().getCity();
        this.aircraft = flight.getAircraft().getName();
        this.departureTime = flight.getDepartureTime();
        this.arrivalTime = flight.getArrivalTime();
        this.price = dynamicPrice;
        this.availableSeats = availableSeats;
        this.totalSeats = flight.getTotalSeats() != null
                ? flight.getTotalSeats() : 60;
        this.operationalStatus = flight.getOperationalStatus();
    }

    // Constructor dùng khi Jackson khôi phục DTO từ JSON trong Redis.
    @JsonCreator
    public FlightSearchResult(
            @JsonProperty("id") String id,
            @JsonProperty("flightNumber") String flightNumber,
            @JsonProperty("airlineName") String airlineName,
            @JsonProperty("sourceCode") String sourceCode,
            @JsonProperty("sourceCity") String sourceCity,
            @JsonProperty("destCode") String destCode,
            @JsonProperty("destCity") String destCity,
            @JsonProperty("aircraft") String aircraft,
            @JsonProperty("departureTime") Instant departureTime,
            @JsonProperty("arrivalTime") Instant arrivalTime,
            @JsonProperty("price") BigDecimal price,
            @JsonProperty("availableSeats") long availableSeats,
            @JsonProperty("totalSeats") int totalSeats,
            @JsonProperty("operationalStatus")
            FlightOperationalStatus operationalStatus) {

        this.id = id;
        this.flightNumber = flightNumber;
        this.airlineName = airlineName;
        this.sourceCode = sourceCode;
        this.sourceCity = sourceCity;
        this.destCode = destCode;
        this.destCity = destCity;
        this.aircraft = aircraft;
        this.departureTime = departureTime;
        this.arrivalTime = arrivalTime;
        this.price = price;
        this.availableSeats = availableSeats;
        this.totalSeats = totalSeats;
        this.operationalStatus = operationalStatus;
    }

    public String getId() { return id; }
    public String getFlightNumber() { return flightNumber; }
    public String getAirlineName() { return airlineName; }
    public String getSourceCode() { return sourceCode; }
    public String getSourceCity() { return sourceCity; }
    public String getDestCode() { return destCode; }
    public String getDestCity() { return destCity; }
    public String getAircraft() { return aircraft; }
    public Instant getDepartureTime() { return departureTime; }
    public Instant getArrivalTime() { return arrivalTime; }
    public BigDecimal getPrice() { return price; }
    public long getAvailableSeats() { return availableSeats; }
    public int getTotalSeats() { return totalSeats; }
    public FlightOperationalStatus getOperationalStatus() {
        return operationalStatus;
    }
}