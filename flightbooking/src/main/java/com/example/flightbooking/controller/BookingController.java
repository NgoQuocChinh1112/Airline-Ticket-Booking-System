package com.example.flightbooking.controller;

import com.example.flightbooking.dto.*;
import com.example.flightbooking.entity.Booking;
import com.example.flightbooking.entity.FlightSeat;
import com.example.flightbooking.exception.ApiException;
import com.example.flightbooking.service.BookingService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/bookings")
public class BookingController {

    private final BookingService bookingService;

    public BookingController(BookingService bookingService) {
        this.bookingService = bookingService;
    }

    @GetMapping("/my-bookings")
    public List<BookingDetailResponse> getMyBookings(Authentication authentication) {
        String userId = (String) authentication.getPrincipal();
        return bookingService.getUserBookings(userId);
    }

    @GetMapping("/lookup")
    public BookingDetailResponse lookupByPnr(
            @RequestParam String pnr,
            @RequestParam String email) {
        return bookingService.lookupBookingByPnr(pnr, email);
    }

    @PostMapping("/hold-seat")
    public FlightSeat holdSeat(Authentication authentication, @Valid @RequestBody HoldSeatRequest req) {
        String userId = (String) authentication.getPrincipal();
        return bookingService.holdSeat(userId, req);
    }

    @PostMapping
    public BookingResponse createBooking(Authentication authentication, @Valid @RequestBody CreateBookingRequest req) {
        String userId = (String) authentication.getPrincipal();
        Booking booking = bookingService.createBooking(userId, req);
        return new BookingResponse(booking);
    }

    @PostMapping("/round-trip")
    public RoundTripBookingResponse createRoundTripBooking(
            Authentication authentication,
            @Valid @RequestBody CreateRoundTripBookingRequest req) {
        String userId = (String) authentication.getPrincipal();
        return bookingService.createRoundTripBooking(userId, req);
    }

    @PostMapping("/{id}/check-in")
    public BookingDetailResponse checkInBooking(Authentication authentication, @PathVariable String id) {
        String userId = (String) authentication.getPrincipal();
        UUID bookingUuid;
        try {
            bookingUuid = UUID.fromString(id);
        } catch (IllegalArgumentException ex) {
            throw ApiException.badRequest("bookingId không hợp lệ");
        }
        return bookingService.checkInBooking(bookingUuid, userId);
    }

    @PostMapping("/{id}/cancel")
    public void cancelBooking(Authentication authentication, @PathVariable String id) {
        String userId = (String) authentication.getPrincipal();
        UUID bookingUuid;
        try {
            bookingUuid = UUID.fromString(id);
        } catch (IllegalArgumentException ex) {
            throw ApiException.badRequest("bookingId không hợp lệ");
        }
        bookingService.cancelBooking(bookingUuid, userId);
    }

    @DeleteMapping("/{flightId}/seats/{seatId}/hold")
    public ResponseEntity<Void> releaseSeatHold(
            Authentication authentication,
            @PathVariable UUID flightId,
            @PathVariable UUID seatId) {
        String userId = (String) authentication.getPrincipal();
        bookingService.releaseSeatHold(userId, flightId, seatId);
        return ResponseEntity.noContent().build();
    }
}