package com.example.flightbooking.pattern.circuitbreaker;

public enum CircuitState {
    CLOSED,
    OPEN,
    HALF_OPEN
}