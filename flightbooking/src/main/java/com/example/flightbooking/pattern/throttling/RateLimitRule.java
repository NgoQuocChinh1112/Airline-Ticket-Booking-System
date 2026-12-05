package com.example.flightbooking.pattern.throttling;

public enum RateLimitRule {

    AUTH_AND_LOOKUP("auth-lookup", 5, 5.0 / 60.0, 60),
    FLIGHT_SEARCH("flight-search", 30, 30.0 / 60.0, 60),
    GENERAL_API("general-api", 60, 1.0, 60);

    private final String bucketName;
    private final int capacity;
    private final double refillTokensPerSecond;
    private final int idleTtlSeconds;

    RateLimitRule(String bucketName, int capacity, double refillTokensPerSecond, int idleTtlSeconds) {
        this.bucketName = bucketName;
        this.capacity = capacity;
        this.refillTokensPerSecond = refillTokensPerSecond;
        this.idleTtlSeconds = idleTtlSeconds;
    }

    public String getBucketName() {
        return bucketName;
    }

    public int getCapacity() {
        return capacity;
    }

    public double getRefillTokensPerSecond() {
        return refillTokensPerSecond;
    }

    public int getIdleTtlSeconds() {
        return idleTtlSeconds;
    }

    public static RateLimitRule resolveForPath(String path) {
        if (path.startsWith("/bookings/lookup") || path.startsWith("/auth/")) {
            return AUTH_AND_LOOKUP;
        }
        if (path.startsWith("/flights/search") || path.startsWith("/flights/calendar-prices")) {
            return FLIGHT_SEARCH;
        }
        return GENERAL_API;
    }
}