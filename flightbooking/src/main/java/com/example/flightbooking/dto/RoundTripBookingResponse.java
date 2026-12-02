package com.example.flightbooking.dto;

import com.example.flightbooking.entity.Booking;
import java.math.BigDecimal;

public class RoundTripBookingResponse {
    private final String bookingGroupCode;
    private final BookingResponse outbound;
    private final BookingResponse returnLeg;
    private final BigDecimal combinedTotalPrice;

    public RoundTripBookingResponse(String bookingGroupCode, Booking outbound, Booking returnLeg) {
        this.bookingGroupCode = bookingGroupCode;
        this.outbound = new BookingResponse(outbound);
        this.returnLeg = new BookingResponse(returnLeg);
        this.combinedTotalPrice = outbound.getTotalPrice().add(returnLeg.getTotalPrice());
    }

    public String getBookingGroupCode() { return bookingGroupCode; }
    public BookingResponse getOutbound() { return outbound; }
    public BookingResponse getReturnLeg() { return returnLeg; }
    public BigDecimal getCombinedTotalPrice() { return combinedTotalPrice; }
}