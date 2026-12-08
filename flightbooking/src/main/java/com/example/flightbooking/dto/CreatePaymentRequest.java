package com.example.flightbooking.dto;

public class CreatePaymentRequest {

    private String bookingId;
    private String bookingGroupCode;
    private String provider; // SKYPAY (mặc định) hoặc VNPAY

    public String getBookingId() { return bookingId; }
    public void setBookingId(String bookingId) { this.bookingId = bookingId; }
    public String getBookingGroupCode() { return bookingGroupCode; }
    public void setBookingGroupCode(String bookingGroupCode) { this.bookingGroupCode = bookingGroupCode; }
    public String getProvider() { return provider; }
    public void setProvider(String provider) { this.provider = provider; }
}