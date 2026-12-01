package com.example.flightbooking.controller;

import com.example.flightbooking.dto.BookingDetailResponse;
import com.example.flightbooking.dto.FlightSearchResult;
import com.example.flightbooking.entity.Airport;
import com.example.flightbooking.service.AdminService;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/admin")
public class AdminController {

    private final AdminService adminService;

    public AdminController(AdminService adminService) {
        this.adminService = adminService;
    }

    @GetMapping("/dashboard")
    public Map<String, Object> getDashboard() {
        return adminService.getDashboardStats();
    }

    @GetMapping("/flights")
    public List<FlightSearchResult> getAllFlights() {
        return adminService.getAllFlights();
    }

    @PostMapping("/flights")
    public FlightSearchResult createFlight(@RequestBody Map<String, Object> payload) {
        return adminService.createFlight(payload);
    }

    @DeleteMapping("/flights/{id}")
    public void deleteFlight(@PathVariable UUID id) {
        adminService.deleteFlight(id);
    }

    @PostMapping("/airports")
    public Airport createAirport(@RequestBody Map<String, String> payload) {
        return adminService.createAirport(
                payload.getOrDefault("code", ""),
                payload.getOrDefault("name", ""),
                payload.getOrDefault("city", "")
        );
    }

    @GetMapping("/bookings")
    public List<BookingDetailResponse> getAllBookings() {
        return adminService.getAllBookings();
    }

    @PostMapping("/bookings/{id}/refund")
    public void approveRefund(@PathVariable UUID id) {
        adminService.approveRefund(id);
    }
}