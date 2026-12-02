package com.example.flightbooking.entity;

public enum FlightOperationalStatus {
    SCHEDULED,  // Đúng giờ / Lên lịch
    BOARDING,   // Đang lên máy bay
    DELAYED,    // Trễ chuyến
    DEPARTED,   // Đã cất cánh
    CANCELLED   // Đã hủy chuyến
}