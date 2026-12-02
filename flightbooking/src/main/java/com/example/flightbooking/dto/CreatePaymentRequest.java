package com.example.flightbooking.dto;

public class CreatePaymentRequest {

    private String bookingId;
    private String bookingGroupCode;

    public String getBookingId() { return bookingId; }
    public void setBookingId(String bookingId) { this.bookingId = bookingId; }
    public String getBookingGroupCode() { return bookingGroupCode; }
    public void setBookingGroupCode(String bookingGroupCode) { this.bookingGroupCode = bookingGroupCode; }
}