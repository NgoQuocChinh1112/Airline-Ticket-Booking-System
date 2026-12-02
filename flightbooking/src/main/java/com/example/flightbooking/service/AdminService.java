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
    private final PaymentRepository paymentRepository;
    private final UserRepository userRepository;
    private final PricingRepository pricingRepository;
    private final PricingService pricingService;
    private final TransactionRepository transactionRepository;

    public AdminService(FlightRepository flightRepository,
                        FlightSeatRepository flightSeatRepository,
                        AirportRepository airportRepository,
                        AircraftRepository aircraftRepository,
                        BookingRepository bookingRepository,
                        PaymentRepository paymentRepository,
                        UserRepository userRepository,
                        PricingRepository pricingRepository,
                        PricingService pricingService,
                        TransactionRepository transactionRepository) {
        this.flightRepository = flightRepository;
        this.flightSeatRepository = flightSeatRepository;
        this.airportRepository = airportRepository;
        this.aircraftRepository = aircraftRepository;
        this.bookingRepository = bookingRepository;
        this.paymentRepository = paymentRepository;
        this.userRepository = userRepository;
        this.pricingRepository = pricingRepository;
        this.pricingService = pricingService;
        this.transactionRepository = transactionRepository;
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
    public FlightSearchResult createFlight(Map<String, Object> payload) {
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

        return new FlightSearchResult(flight, economyPrice, 60);
    }

    @Transactional
    public void deleteFlight(UUID flightId) {
        Flight flight = flightRepository.findById(flightId)
                .orElseThrow(() -> ApiException.notFound("Không tìm thấy chuyến bay"));

        boolean hasActiveBookings = bookingRepository.existsByFlightIdAndStatusIn(
                flightId, List.of(BookingStatus.CONFIRMED, BookingStatus.PENDING)
        );
        if (hasActiveBookings) {
            throw ApiException.badRequest("Không thể xóa chuyến bay đang có hành khách đặt vé");
        }

        pricingRepository.deleteAll(pricingRepository.findByFlightId(flightId));
        flightSeatRepository.deleteAll(flightSeatRepository.findByFlightIdOrderBySeatNumberAsc(flightId));
        flightRepository.delete(flight);
    }

    @Transactional
    public Airport createAirport(String code, String name, String city) {
        String cleanCode = code.trim().toUpperCase();
        if (airportRepository.findByCode(cleanCode).isPresent()) {
            throw ApiException.conflict("Mã sân bay " + cleanCode + " đã tồn tại");
        }
        return airportRepository.save(new Airport(cleanCode, name.trim(), city.trim()));
    }

    @Transactional(readOnly = true)
    public List<BookingDetailResponse> getAllBookings() {
        return bookingRepository.findAllByOrderByCreatedAtDesc().stream()
                .map(b -> new BookingDetailResponse(b, paymentRepository.findByBookingId(b.getId()).orElse(null)))
                .toList();
    }

    /** Khóa Booking trước Payment, đồng nhất với IPN, Sandbox và cancelBooking. */
    @Transactional
    public void approveRefund(UUID bookingId) {
        Booking booking = bookingRepository.findByIdForUpdate(bookingId)
                .orElseThrow(() -> ApiException.notFound("Không tìm thấy booking"));

        Payment payment = paymentRepository.findByBookingIdForUpdate(bookingId)
                .orElseThrow(() -> ApiException.notFound("Không tìm thấy giao dịch thanh toán"));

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
    }
}