package com.example.flightbooking.dto;

import java.math.BigDecimal;

public class CalendarPriceDto {
    private String date;
    private int flightCount;
    private BigDecimal lowestPrice;

    public CalendarPriceDto(String date, int flightCount, BigDecimal lowestPrice) {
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