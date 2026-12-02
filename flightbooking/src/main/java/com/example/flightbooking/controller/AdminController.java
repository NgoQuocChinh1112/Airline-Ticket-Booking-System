package com.example.flightbooking.controller;

import com.example.flightbooking.dto.BookingDetailResponse;
import com.example.flightbooking.dto.FlightSearchResult;
import com.example.flightbooking.entity.Airport;
import com.example.flightbooking.entity.AuditLog;
import com.example.flightbooking.entity.Voucher;
import com.example.flightbooking.service.AdminService;
import org.springframework.security.core.Authentication;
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
    public FlightSearchResult createFlight(Authentication auth, @RequestBody Map<String, Object> payload) {
        return adminService.createFlight((String) auth.getPrincipal(), payload);
    }

    @PatchMapping("/flights/{id}/status")
    public FlightSearchResult updateFlightStatus(
            Authentication auth,
            @PathVariable UUID id,
            @RequestBody Map<String, String> payload) {
        return adminService.updateFlightOperationalStatus(
                (String) auth.getPrincipal(),
                id,
                payload.getOrDefault("status", "SCHEDULED")
        );
    }

    @DeleteMapping("/flights/{id}")
    public void deleteFlight(Authentication auth, @PathVariable UUID id) {
        adminService.deleteFlight((String) auth.getPrincipal(), id);
    }

    @PostMapping("/airports")
    public Airport createAirport(Authentication auth, @RequestBody Map<String, String> payload) {
        return adminService.createAirport(
                (String) auth.getPrincipal(),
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
    public void approveRefund(Authentication auth, @PathVariable UUID id) {
        adminService.approveRefund((String) auth.getPrincipal(), id);
    }

    @GetMapping("/vouchers")
    public List<Voucher> getAllVouchers() {
        return adminService.getAllVouchers();
    }

    @PostMapping("/vouchers")
    public Voucher createVoucher(Authentication auth, @RequestBody Map<String, Object> payload) {
        return adminService.createVoucher((String) auth.getPrincipal(), payload);
    }

    @PatchMapping("/vouchers/{id}/toggle")
    public Voucher toggleVoucher(Authentication auth, @PathVariable UUID id) {
        return adminService.toggleVoucher((String) auth.getPrincipal(), id);
    }

    @GetMapping("/audit-logs")
    public List<AuditLog> getAuditLogs() {
        return adminService.getRecentAuditLogs();
    }
}