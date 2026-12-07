package com.example.flightbooking.service;

import com.example.flightbooking.dto.BookingDetailResponse;
import com.example.flightbooking.dto.FlightSearchResult;
import com.example.flightbooking.entity.*;
import com.example.flightbooking.exception.ApiException;
import com.example.flightbooking.repository.*;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Service
public class AdminService {

    private final FlightRepository flightRepository;
    private final FlightSeatRepository flightSeatRepository;
    private final AirportRepository airportRepository;
    private final AircraftRepository aircraftRepository;
    private final BookingRepository bookingRepository;
    private final BookingService bookingService;
    private final PaymentRepository paymentRepository;
    private final UserRepository userRepository;
    private final PricingRepository pricingRepository;
    private final PricingService pricingService;
    private final TransactionRepository transactionRepository;
    private final VoucherRepository voucherRepository;
    private final AuditLogRepository auditLogRepository;
    private final CacheInvalidationService cacheInvalidationService;

    public AdminService(FlightRepository flightRepository,
                        FlightSeatRepository flightSeatRepository,
                        AirportRepository airportRepository,
                        AircraftRepository aircraftRepository,
                        BookingRepository bookingRepository,
                        BookingService bookingService,
                        PaymentRepository paymentRepository,
                        UserRepository userRepository,
                        PricingRepository pricingRepository,
                        PricingService pricingService,
                        TransactionRepository transactionRepository,
                        VoucherRepository voucherRepository,
                        AuditLogRepository auditLogRepository,
                        CacheInvalidationService cacheInvalidationService) {
        this.flightRepository = flightRepository;
        this.flightSeatRepository = flightSeatRepository;
        this.airportRepository = airportRepository;
        this.aircraftRepository = aircraftRepository;
        this.bookingRepository = bookingRepository;
        this.bookingService = bookingService;
        this.paymentRepository = paymentRepository;
        this.userRepository = userRepository;
        this.pricingRepository = pricingRepository;
        this.pricingService = pricingService;
        this.transactionRepository = transactionRepository;
        this.voucherRepository = voucherRepository;
        this.auditLogRepository = auditLogRepository;
        this.cacheInvalidationService = cacheInvalidationService;
    }

    private void recordAudit(String actorUserId, String action, String targetCode, String details) {
        String actorEmail = userRepository.findById(UUID.fromString(actorUserId))
                .map(User::getEmail)
                .orElse("admin@skybooking.vn");
        auditLogRepository.save(new AuditLog(actorEmail, action, targetCode, details));
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getDashboardStats() {
        List<Booking> allBookings = bookingRepository.findAll();
        List<Payment> allPayments = paymentRepository.findAll();

        BigDecimal totalRevenue = allPayments.stream()
                .filter(p -> p.getStatus() == PaymentStatus.PAID)
                .map(Payment::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        long confirmedCount = allBookings.stream()
                .filter(b -> b.getStatus() == BookingStatus.CONFIRMED)
                .count();

        long pendingRefundCount = allPayments.stream()
                .filter(p -> p.getStatus() == PaymentStatus.REFUND_REQUIRED)
                .count();

        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("totalRevenue", totalRevenue);
        stats.put("totalBookings", allBookings.size());
        stats.put("confirmedBookings", confirmedCount);
        stats.put("pendingRefunds", pendingRefundCount);
        stats.put("totalFlights", flightRepository.count());
        stats.put("totalUsers", userRepository.count());
        return stats;
    }

    @Transactional(readOnly = true)
    public List<FlightSearchResult> getAllFlights() {
        return flightRepository.findAll(Sort.by(Sort.Direction.ASC, "departureTime")).stream()
                .map(f -> new FlightSearchResult(
                        f,
                        pricingService.calculateCurrentPrice(f.getId()),
                        f.getAvailableSeats() != null ? f.getAvailableSeats() : 60
                ))
                .toList();
    }

    @Transactional
    public FlightSearchResult createFlight(String actorUserId, Map<String, Object> payload) {
        String flightNumber = String.valueOf(payload.getOrDefault("flightNumber", "")).trim().toUpperCase();
        String airlineName = String.valueOf(payload.getOrDefault("airlineName", "Vietnam Airlines")).trim();
        String sourceCode = String.valueOf(payload.getOrDefault("sourceCode", "")).trim().toUpperCase();
        String destCode = String.valueOf(payload.getOrDefault("destCode", "")).trim().toUpperCase();
        String departureTimeRaw = String.valueOf(payload.getOrDefault("departureTime", "")).trim();
        long durationHours = Long.parseLong(String.valueOf(payload.getOrDefault("durationHours", "2")));
        BigDecimal economyPrice = new BigDecimal(String.valueOf(payload.getOrDefault("economyPrice", "1200000")));
        BigDecimal businessPrice = new BigDecimal(String.valueOf(payload.getOrDefault("businessPrice", "3000000")));

        if (flightNumber.isBlank() || sourceCode.isBlank() || destCode.isBlank() || departureTimeRaw.isBlank()) {
            throw ApiException.badRequest("Vui lòng điền đầy đủ thông tin chuyến bay");
        }
        if (sourceCode.equals(destCode)) {
            throw ApiException.badRequest("Sân bay đi và sân bay đến không được trùng nhau");
        }

        Airport source = airportRepository.findByCode(sourceCode)
                .orElseThrow(() -> ApiException.notFound("Không tìm thấy sân bay đi: " + sourceCode));
        Airport dest = airportRepository.findByCode(destCode)
                .orElseThrow(() -> ApiException.notFound("Không tìm thấy sân bay đến: " + destCode));

        Aircraft aircraft = aircraftRepository.findAll().stream().findFirst()
                .orElseGet(() -> aircraftRepository.save(new Aircraft("Airbus A321", 60)));

        Instant departureTime = LocalDateTime.parse(departureTimeRaw).toInstant(ZoneOffset.UTC);

        Flight flight = new Flight();
        flight.setFlightNumber(flightNumber);
        flight.setAirlineName(airlineName);
        flight.setAircraft(aircraft);
        flight.setSourceAirport(source);
        flight.setDestAirport(dest);
        flight.setDepartureTime(departureTime);
        flight.setArrivalTime(departureTime.plus(durationHours, ChronoUnit.HOURS));
        flight.setTotalSeats(60);
        flight.setAvailableSeats(60);
        flight.setOperationalStatus(FlightOperationalStatus.SCHEDULED);
        flight = flightRepository.save(flight);

        FlightPricingRule rule = new FlightPricingRule();
        rule.setFlight(flight);
        rule.setOccupancyPercentage(0.75);
        rule.setPriceMultiplier(new BigDecimal("1.20"));
        pricingRepository.save(rule);

        List<FlightSeat> seats = new ArrayList<>();
        String[] cols = {"A", "B", "C", "D", "E", "F"};
        for (int row = 1; row <= 10; row++) {
            for (String col : cols) {
                FlightSeat seat = new FlightSeat();
                seat.setFlight(flight);
                seat.setSeatNumber(row + col);
                seat.setStatus(SeatStatus.AVAILABLE);
                if (row <= 2) {
                    seat.setSeatClass("BUSINESS");
                    seat.setPrice(businessPrice);
                    seat.setHandBaggage("02 kiện (10kg/kiện)");
                    seat.setCheckedBaggage("01 kiện 32kg");
                    seat.setAllowDateChange(true);
                    seat.setAllowRefund(true);
                    seat.setFareNote("Miễn phí đổi ngày bay; Được hoàn hủy vé");
                } else {
                    seat.setSeatClass("ECONOMY");
                    seat.setPrice(economyPrice);
                    seat.setHandBaggage("01 kiện 07kg");
                    seat.setCheckedBaggage("0kg (Mua thêm nếu có nhu cầu)");
                    seat.setAllowDateChange(true);
                    seat.setAllowRefund(false);
                    seat.setFareNote("Thu phí đổi ngày bay 350.000đ + chênh lệch giá vé; Không hoàn vé");
                }
                seats.add(seat);
            }
        }
        flightSeatRepository.saveAll(seats);

        recordAudit(actorUserId, "CREATE_FLIGHT", flightNumber,
                "Mở bán chuyến bay " + airlineName + " (" + sourceCode + " → " + destCode + ")");
        // Xóa Cache tìm kiếm sau khi transaction tạo chuyến bay commit thành công.
        cacheInvalidationService.evictFlightReadCachesAfterCommit();
        return new FlightSearchResult(flight, economyPrice, 60);
    }

    @Transactional
    public FlightSearchResult updateFlightOperationalStatus(String actorUserId, UUID flightId, String rawStatus) {
        Flight flight = flightRepository.findById(flightId)
                .orElseThrow(() -> ApiException.notFound("Không tìm thấy chuyến bay"));

        FlightOperationalStatus nextStatus;
        try {
            nextStatus = FlightOperationalStatus.valueOf(rawStatus.trim().toUpperCase());
        } catch (Exception ex) {
            throw ApiException.badRequest("Trạng thái chuyến bay không hợp lệ");
        }

        FlightOperationalStatus oldStatus = flight.getOperationalStatus();
        flight.setOperationalStatus(nextStatus);
        flightRepository.save(flight);

        recordAudit(actorUserId, "UPDATE_FLIGHT_STATUS", flight.getFlightNumber(),
                "Đổi trạng thái chuyến bay từ " + oldStatus + " → " + nextStatus);
        // Xóa Cache vì trạng thái chuyến bay ảnh hưởng đến kết quả tìm kiếm.
        cacheInvalidationService.evictFlightReadCachesAfterCommit();
        return new FlightSearchResult(
                flight,
                pricingService.calculateCurrentPrice(flight.getId()),
                flight.getAvailableSeats() != null ? flight.getAvailableSeats() : 60
        );
    }

    @Transactional
    public void deleteFlight(String actorUserId, UUID flightId) {
        Flight flight = flightRepository.findById(flightId)
                .orElseThrow(() -> ApiException.notFound("Không tìm thấy chuyến bay"));

        boolean hasActiveBookings = bookingRepository.existsByFlightIdAndStatusIn(
                flightId, List.of(BookingStatus.CONFIRMED, BookingStatus.PENDING)
        );
        if (hasActiveBookings) {
            throw ApiException.badRequest("Không thể xóa chuyến bay đang có hành khách đặt vé");
        }

        String flightNo = flight.getFlightNumber();
        pricingRepository.deleteAll(pricingRepository.findByFlightId(flightId));
        flightSeatRepository.deleteAll(flightSeatRepository.findByFlightIdOrderBySeatNumberAsc(flightId));
        flightRepository.delete(flight);

        recordAudit(actorUserId, "DELETE_FLIGHT", flightNo, "Xóa chuyến bay khỏi lịch khai thác");
        // Xóa Cache sau khi xóa chuyến bay thành công.
        cacheInvalidationService.evictFlightReadCachesAfterCommit();
    }

    @Transactional
    public Airport createAirport(String actorUserId, String code, String name, String city) {
        String cleanCode = code.trim().toUpperCase();
        if (airportRepository.findByCode(cleanCode).isPresent()) {
            throw ApiException.conflict("Mã sân bay " + cleanCode + " đã tồn tại");
        }
        Airport saved = airportRepository.save(
                new Airport(cleanCode, name.trim(), city.trim())
        );
        // Evict airport cache only after the database transaction commits
        cacheInvalidationService.evictAirportListAfterCommit();
        recordAudit(
                actorUserId,
                "CREATE_AIRPORT",
                cleanCode,
                "Thêm sân bay " + name + " (" + city + ")"
        );

        return saved;
    }

    @Transactional(readOnly = true)
    public List<BookingDetailResponse> getAllBookings() {
        return bookingRepository.findAllByOrderByCreatedAtDesc().stream()
                .map(b -> new BookingDetailResponse(b, bookingService.resolvePaymentForBooking(b)))
                .toList();
    }

    @Transactional
    public void approveRefund(String actorUserId, UUID bookingId) {
        Booking booking = bookingRepository.findById(bookingId)
                .orElseThrow(() -> ApiException.notFound("Không tìm thấy booking"));

        Payment payment = bookingService.resolvePaymentForBooking(booking);
        if (payment == null) {
            throw ApiException.notFound("Không tìm thấy giao dịch thanh toán");
        }

        if (payment.getStatus() != PaymentStatus.REFUND_REQUIRED) {
            throw ApiException.badRequest("Giao dịch không nằm trong diện chờ hoàn tiền");
        }

        payment.setStatus(PaymentStatus.REFUNDED);
        paymentRepository.save(payment);

        Transaction txn = new Transaction();
        txn.setBooking(booking);
        txn.setAmount(payment.getAmount());
        txn.setPaymentMethod(payment.getProvider());
        txn.setStatus(TransactionStatus.REFUND);
        txn.setGatewayTxnId(payment.getGatewayTransactionId());
        txn.setRawLog("Admin xác nhận hoàn tiền thành công cho PNR " + booking.getPnrCode());
        transactionRepository.save(txn);

        recordAudit(actorUserId, "APPROVE_REFUND", booking.getPnrCode(),
                "Duyệt hoàn tiền " + payment.getAmount().toBigInteger() + "đ cho hồ sơ " + booking.getPnrCode());
    }

    @Transactional(readOnly = true)
    public List<Voucher> getAllVouchers() {
        return voucherRepository.findAllByOrderByExpiresAtDesc();
    }

    @Transactional
    public Voucher createVoucher(String actorUserId, Map<String, Object> payload) {
        String code = String.valueOf(payload.getOrDefault("code", "")).trim().toUpperCase();
        String description = String.valueOf(payload.getOrDefault("description", "")).trim();
        String discountType = String.valueOf(payload.getOrDefault("discountType", "FIXED")).trim().toUpperCase();
        BigDecimal discountValue = new BigDecimal(String.valueOf(payload.getOrDefault("discountValue", "100000")));
        String maxRaw = String.valueOf(payload.getOrDefault("maxDiscountAmount", "")).trim();
        BigDecimal minOrder = new BigDecimal(String.valueOf(payload.getOrDefault("minOrderAmount", "0")));
        int usageLimit = Integer.parseInt(String.valueOf(payload.getOrDefault("usageLimit", "50")));
        int validDays = Integer.parseInt(String.valueOf(payload.getOrDefault("validDays", "30")));

        if (code.isBlank() || description.isBlank()) {
            throw ApiException.badRequest("Vui lòng nhập đầy đủ mã và mô tả khuyến mãi");
        }
        if (voucherRepository.findByCodeIgnoreCase(code).isPresent()) {
            throw ApiException.conflict("Mã giảm giá " + code + " đã tồn tại");
        }

        Voucher v = new Voucher();
        v.setCode(code);
        v.setDescription(description);
        v.setDiscountType(discountType);
        v.setDiscountValue(discountValue);
        if (!maxRaw.isBlank()) {
            v.setMaxDiscountAmount(new BigDecimal(maxRaw));
        }
        v.setMinOrderAmount(minOrder);
        v.setUsageLimit(usageLimit);
        v.setExpiresAt(Instant.now().plus(validDays, ChronoUnit.DAYS));
        v.setActive(true);
        Voucher saved = voucherRepository.save(v);

        recordAudit(actorUserId, "CREATE_VOUCHER", code, "Phát hành mã giảm giá: " + description);
        return saved;
    }

    @Transactional
    public Voucher toggleVoucher(String actorUserId, UUID voucherId) {
        Voucher v = voucherRepository.findById(voucherId)
                .orElseThrow(() -> ApiException.notFound("Không tìm thấy mã giảm giá"));
        v.setActive(!v.isActive());
        Voucher saved = voucherRepository.save(v);
        recordAudit(actorUserId, "TOGGLE_VOUCHER", v.getCode(),
                (v.isActive() ? "Kích hoạt lại" : "Tạm ngưng") + " mã giảm giá " + v.getCode());
        return saved;
    }

    @Transactional(readOnly = true)
    public List<AuditLog> getRecentAuditLogs() {
        return auditLogRepository.findTop50ByOrderByCreatedAtDesc();
    }
}