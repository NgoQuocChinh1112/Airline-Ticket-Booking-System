package com.example.flightbooking.entity;

public enum BookingConfirmationResult {
    CONFIRMED,  // xác nhận booking thành công
    ALREADY_CONFIRMED,  // booking được xác nhận từ trước
    BOOKING_EXPIRED,    // booking hết hạn
    SEAT_UNAVAILABLE,   // Booking còn PENDING nhưng có ghế không còn thuộc quyền giữ của khách
    NOT_CONFIRMABLE     // Booking ở trạng thái không cho phép xác nhận, ví dụ CANCELLED
}