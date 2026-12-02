package com.example.flightbooking.dto;

import com.example.flightbooking.entity.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public class BookingDetailResponse {

    private final UUID id;
    private final String pnrCode;
    private final String bookingGroupCode;
    private final BookingStatus status;
    private final String voucherCode;
    private final BigDecimal discountAmount;
    private final BigDecimal totalPrice;
    private final boolean checkedIn;
    private final Instant checkedInAt;
    private final Instant createdAt;
    private final String userEmail;
    private final String userFullName;
    private final String flightNumber;
    private final String airlineName;
    private final String aircraft;
    private final FlightOperationalStatus flightStatus;
    private final String sourceCode;
    private final String sourceCity;
    private final String destCode;
    private final String destCity;
    private final Instant departureTime;
    private final Instant arrivalTime;
    private final List<String> seats;
    private final List<String> passengers;
    private final List<String> ancillaries;
    private final boolean allowRefund;
    private final PaymentStatus paymentStatus;
    private final String paymentCode;

    public BookingDetailResponse(Booking booking, Payment payment) {
        Flight flight = booking.getFlight();
        this.id = booking.getId();
        this.pnrCode = booking.getPnrCode();
        this.bookingGroupCode = booking.getBookingGroupCode();
        this.status = booking.getStatus();
        this.voucherCode = booking.getVoucherCode();
        this.discountAmount = booking.getDiscountAmount();
        this.totalPrice = booking.getTotalPrice();
        this.checkedIn = booking.isCheckedIn();
        this.checkedInAt = booking.getCheckedInAt();
        this.createdAt = booking.getCreatedAt();
        this.userEmail = booking.getUser().getEmail();
        this.userFullName = booking.getUser().getFullName();
        this.flightNumber = flight.getFlightNumber();
        this.airlineName = flight.getAirlineName();
        this.aircraft = flight.getAircraft().getName();
        this.flightStatus = flight.getOperationalStatus();
        this.sourceCode = flight.getSourceAirport().getCode();
        this.sourceCity = flight.getSourceAirport().getCity();
        this.destCode = flight.getDestAirport().getCode();
        this.destCity = flight.getDestAirport().getCity();
        this.departureTime = flight.getDepartureTime();
        this.arrivalTime = flight.getArrivalTime();
        this.seats = booking.getSeats().stream()
                .map(bs -> bs.getFlightSeat().getSeatNumber() + " (" + bs.getFlightSeat().getSeatClass() + ")")
                .toList();
        this.passengers = booking.getPassengers().stream()
                .map(p -> p.getFullName() + " • HC/CCCD: " + p.getPassportNumber())
                .toList();
        this.ancillaries = booking.getAncillaries().stream()
                .map(ba -> ba.getAncillaryItem().getName() + " x" + ba.getQuantity())
                .toList();
        this.allowRefund = booking.getStatus() == BookingStatus.PENDING
                || (booking.getStatus() == BookingStatus.CONFIRMED
                    && booking.getSeats().stream().allMatch(bs -> bs.getFlightSeat().isAllowRefund()));
        this.paymentStatus = payment != null ? payment.getStatus() : null;
        this.paymentCode = payment != null ? payment.getPaymentCode() : null;
    }

    public UUID getId() { return id; }
    public String getPnrCode() { return pnrCode; }
    public String getBookingGroupCode() { return bookingGroupCode; }
    public BookingStatus getStatus() { return status; }
    public String getVoucherCode() { return voucherCode; }
    public BigDecimal getDiscountAmount() { return discountAmount; }
    public BigDecimal getTotalPrice() { return totalPrice; }
    public boolean isCheckedIn() { return checkedIn; }
    public Instant getCheckedInAt() { return checkedInAt; }
    public Instant getCreatedAt() { return createdAt; }
    public String getUserEmail() { return userEmail; }
    public String getUserFullName() { return userFullName; }
    public String getFlightNumber() { return flightNumber; }
    public String getAirlineName() { return airlineName; }
    public String getAircraft() { return aircraft; }
    public FlightOperationalStatus getFlightStatus() { return flightStatus; }
    public String getSourceCode() { return sourceCode; }
    public String getSourceCity() { return sourceCity; }
    public String getDestCode() { return destCode; }
    public String getDestCity() { return destCity; }
    public Instant getDepartureTime() { return departureTime; }
    public Instant getArrivalTime() { return arrivalTime; }
    public List<String> getSeats() { return seats; }
    public List<String> getPassengers() { return passengers; }
    public List<String> getAncillaries() { return ancillaries; }
    public boolean isAllowRefund() { return allowRefund; }
    public PaymentStatus getPaymentStatus() { return paymentStatus; }
    public String getPaymentCode() { return paymentCode; }
}