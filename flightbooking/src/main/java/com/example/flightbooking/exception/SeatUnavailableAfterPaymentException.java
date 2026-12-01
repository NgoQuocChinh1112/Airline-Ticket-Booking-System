package com.example.flightbooking.exception;

import org.springframework.http.HttpStatus;

public class SeatUnavailableAfterPaymentException extends ApiException {
    public SeatUnavailableAfterPaymentException(String message) {
        super(HttpStatus.CONFLICT, message);
    }
}