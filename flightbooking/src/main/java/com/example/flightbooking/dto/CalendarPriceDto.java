package com.example.flightbooking.dto;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;

public class CalendarPriceDto {

    private String date;
    private int flightCount;
    private BigDecimal lowestPrice;

    @JsonCreator
    public CalendarPriceDto(
            @JsonProperty("date") String date,
            @JsonProperty("flightCount") int flightCount,
            @JsonProperty("lowestPrice") BigDecimal lowestPrice) {

        this.date = date;
        this.flightCount = flightCount;
        this.lowestPrice = lowestPrice;
    }

    public String getDate() {
        return date;
    }

    public int getFlightCount() {
        return flightCount;
    }

    public BigDecimal getLowestPrice() {
        return lowestPrice;
    }
}