package com.example.flightbooking.service;

import com.example.flightbooking.dto.BookingDetailResponse;
import com.example.flightbooking.dto.CreateBookingRequest;
import com.example.flightbooking.dto.HoldSeatRequest;
import com.example.flightbooking.dto.PassengerDto;
import com.example.flightbooking.entity.*;
import com.example.flightbooking.exception.ApiException;
import com.example.flightbooking.repository.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.*;

@Service
public class BookingService {

    private final FlightRepository flightRepository;
    private final FlightSeatRepository flightSeatRepository;
    private final BookingRepository bookingRepository;
    private final UserRepository userRepository;
    private final PaymentRepository paymentRepository;
    private final AncillaryItemRepository ancillaryItemRepository;
    private final TransactionRepository transactionRepository;
    private final RedisLockService redisLockService;
    private final PricingService pricingService;
    private final long holdSeconds;

    public BookingService(FlightRepository flightRepository,
                          FlightSeatRepository flightSeatRepository,
                          BookingRepository bookingRepository,
                          UserRepository userRepository,
                          PaymentRepository paymentRepository,
                          AncillaryItemRepository ancillaryItemRepository,
                          TransactionRepository transactionRepository,
                          RedisLockService redisLockService,
                          PricingService pricingService,
                          @Value("${app.seat-hold-seconds}") long holdSeconds) {
        this.flightRepository = flightRepository;
        this.flightSeatRepository = flightSeatRepository;
        this.bookingRepository = bookingRepository;
        this.userRepository = userRepository;
        this.paymentRepository = paymentRepository;
        this.ancillaryItemRepository = ancillaryItemRepository;
        this.transactionRepository = transactionRepository;
        this.redisLockService = redisLockService;
        this.pricingService = pricingService;
        this.holdSeconds = holdSeconds;
    }

    /** BƯỚC 1: Giữ ghế tạm thời. */
    @Transactional
    public FlightSeat holdSeat(String userId, HoldSeatRequest req) {
        UUID flightId = parseUuid(req.getFlightId(), "flightId không hợp lệ");
        UUID seatId = parseUuid(req.getSeatId(), "seatId không hợp lệ");

        boolean locked = redisLockService.acquireSeatLock(
                req.getFlightId(), req.getSeatId(), userId, holdSeconds);
        if (!locked) {
            throw ApiException.badRequest("Ghế này đang được người khác chọn hoặc xử lý");
        }

        try {
            FlightSeat seat = flightSeatRepository.findByIdForUpdate(seatId)
                    .orElseThrow(() -> ApiException.notFound("Không tìm thấy ghế"));

            if (!seat.getFlight().getId().equals(flightId)) {
                throw ApiException.badRequest("Ghế không thuộc chuyến bay đã chọn");
            }

            Instant now = Instant.now();
            if (seat.getStatus() == SeatStatus.BOOKED) {
                throw ApiException.badRequest("Ghế đã được đặt chính thức");
            }

            if (seat.getStatus() == SeatStatus.HELD
                    && seat.getHeldUntil() != null
                    && seat.getHeldUntil().isAfter(now)
                    && !userId.equals(seat.getHeldBy())) {
                throw ApiException.badRequest("Ghế đang được giữ bởi người dùng khác");
            }

            seat.setStatus(SeatStatus.HELD);
            seat.setHeldBy(userId);
            seat.setHeldUntil(now.plusSeconds(holdSeconds));
            return flightSeatRepository.save(seat);
        } catch (RuntimeException ex) {
            // Nếu transaction DB thất bại thì nhả Redis lock đã lấy ở đầu phương thức.
            redisLockService.releaseSeatLock(req.getFlightId(), req.getSeatId(), userId);
            throw ex;
        }
    }

    /** BƯỚC 2: Tạo Booking PENDING (bao gồm ghế, hành khách và dịch vụ bổ trợ). */
    @Transactional
    public Booking createBooking(String userId, CreateBookingRequest req) {
        UUID userUuid = parseUuid(userId, "userId không hợp lệ");
        UUID flightUuid = parseUuid(req.getFlightId(), "flightId không hợp lệ");

        if (req.getSeatIds() == null || req.getPassengers() == null
                || req.getSeatIds().size() != req.getPassengers().size()) {
            throw ApiException.badRequest("Số lượng ghế và thông tin hành khách phải bằng nhau");
        }

        List<UUID> seatUuids = req.getSeatIds().stream()
                .map(id -> parseUuid(id, "seatId không hợp lệ: " + id))
                .distinct()
                .sorted()
                .toList();

        if (seatUuids.size() != req.getSeatIds().size()) {
            throw ApiException.badRequest("Danh sách ghế bị trùng lặp");
        }

        User user = userRepository.findById(userUuid)
                .orElseThrow(() -> ApiException.notFound("Không tìm thấy người dùng"));

        // Luồng tạo Booking chưa có Booking/Payment để khóa; khóa Flight rồi đến Seat.
        Flight flight = flightRepository.findByIdForUpdate(flightUuid)
                .orElseThrow(() -> ApiException.notFound("Không tìm thấy chuyến bay"));

        List<FlightSeat> seats = seatUuids.isEmpty()
                ? List.of()
                : flightSeatRepository.findByIdInForUpdate(seatUuids);
        if (seats.size() != seatUuids.size()) {
            throw ApiException.badRequest("Danh sách ghế không hợp lệ");
        }

        Instant now = Instant.now();
        for (FlightSeat seat : seats) {
            if (!seat.getFlight().getId().equals(flightUuid)) {
                throw ApiException.badRequest("Ghế " + seat.getSeatNumber() + " không thuộc chuyến bay này");
            }
            if (seat.getStatus() != SeatStatus.HELD
                    || !userId.equals(seat.getHeldBy())
                    || seat.getHeldUntil() == null
                    || !seat.getHeldUntil().isAfter(now)) {
                throw ApiException.badRequest(
                        "Ghế " + seat.getSeatNumber() + " đã hết thời gian giữ chỗ hoặc không thuộc về bạn");
            }
        }

        BigDecimal multiplier = pricingService.calculateMultiplier(flight.getId());
        BigDecimal totalPrice = BigDecimal.ZERO;
        for (FlightSeat seat : seats) {
            BigDecimal actualSeatPrice = seat.getPrice()
                    .multiply(multiplier)
                    .setScale(0, RoundingMode.HALF_UP);
            totalPrice = totalPrice.add(actualSeatPrice);
        }

        Booking booking = new Booking();
        booking.setUser(user);
        booking.setFlight(flight);
        booking.setStatus(BookingStatus.PENDING);

        if (req.getAncillaries() != null) {
            for (CreateBookingRequest.AncillaryRequest ancReq : req.getAncillaries()) {
                if (ancReq.getQuantity() == null || ancReq.getQuantity() <= 0) {
                    continue;
                }

                UUID itemId = parseUuid(ancReq.getAncillaryItemId(), "ancillaryItemId không hợp lệ");
                AncillaryItem item = ancillaryItemRepository.findById(itemId)
                        .orElseThrow(() -> ApiException.notFound("Không tìm thấy dịch vụ bổ trợ"));

                BookingAncillary ba = new BookingAncillary();
                ba.setBooking(booking);
                ba.setAncillaryItem(item);
                ba.setQuantity(ancReq.getQuantity());
                ba.setUnitPrice(item.getPrice());
                booking.getAncillaries().add(ba);
                totalPrice = totalPrice.add(item.getPrice().multiply(BigDecimal.valueOf(ancReq.getQuantity())));
            }
        }

        booking.setTotalPrice(totalPrice);
        Map<String, PassengerDto> seatIdToPassenger = mapSeatToPassenger(req);

        for (FlightSeat seat : seats) {
            BookingSeat bookingSeat = new BookingSeat();
            bookingSeat.setBooking(booking);
            bookingSeat.setFlightSeat(seat);
            booking.getSeats().add(bookingSeat);

            PassengerDto passengerDto = seatIdToPassenger.get(seat.getId().toString());
            if (passengerDto == null) {
                throw ApiException.badRequest("Thiếu thông tin hành khách cho ghế " + seat.getSeatNumber());
            }

            Passenger passenger = new Passenger();
            passenger.setBooking(booking);
            passenger.setFullName(passengerDto.getFullName().trim());
            passenger.setPassportNumber(passengerDto.getPassportNumber().trim());
            passenger.setDob(parseDob(passengerDto.getDob()));
            booking.getPassengers().add(passenger);
        }

        if (flight.getAvailableSeats() != null) {
            flight.setAvailableSeats(Math.max(0, flight.getAvailableSeats() - seats.size()));
            flightRepository.save(flight);
        }

        return bookingRepository.save(booking);
    }

    private Map<String, PassengerDto> mapSeatToPassenger(CreateBookingRequest req) {
        Map<String, PassengerDto> map = new HashMap<>();
        for (int i = 0; i < req.getSeatIds().size(); i++) {
            map.put(req.getSeatIds().get(i), req.getPassengers().get(i));
        }
        return map;
    }

    /**
     * Xác nhận Booking sau khi cổng thanh toán báo thành công.
     * Khi được gọi từ PaymentService, Booking và Payment đã được khóa theo thứ tự
     * Booking -> Payment; phương thức này tiếp tục khóa Flight -> FlightSeat.
     */
    @Transactional
    public BookingConfirmationResult confirmBooking(UUID bookingId) {
        Booking booking = bookingRepository.findByIdForUpdate(bookingId)
                .orElseThrow(() -> ApiException.notFound("Không tìm thấy booking"));

        if (booking.getStatus() == BookingStatus.CONFIRMED) {
            return BookingConfirmationResult.ALREADY_CONFIRMED;
        }
        if (booking.getStatus() == BookingStatus.EXPIRED) {
            return BookingConfirmationResult.BOOKING_EXPIRED;
        }
        if (booking.getStatus() != BookingStatus.PENDING) {
            return BookingConfirmationResult.NOT_CONFIRMABLE;
        }

        String customerId = booking.getUser().getId().toString();
        UUID flightId = booking.getFlight().getId();

        Flight flight = flightRepository.findByIdForUpdate(flightId)
                .orElseThrow(() -> ApiException.notFound("Không tìm thấy chuyến bay của booking"));

        List<UUID> seatIds = booking.getSeats().stream()
                .map(bs -> bs.getFlightSeat().getId())
                .distinct()
                .sorted()
                .toList();
        if (seatIds.isEmpty()) {
            booking.setStatus(BookingStatus.CANCELLED);
            bookingRepository.save(booking);
            return BookingConfirmationResult.NOT_CONFIRMABLE;
        }

        List<FlightSeat> lockedSeats = flightSeatRepository.findByIdInForUpdate(seatIds);
        if (lockedSeats.size() != seatIds.size()) {
            booking.setStatus(BookingStatus.CANCELLED);
            bookingRepository.save(booking);
            return BookingConfirmationResult.SEAT_UNAVAILABLE;
        }

        Instant now = Instant.now();
        boolean allSeatsValid = lockedSeats.stream().allMatch(seat ->
                seat.getStatus() == SeatStatus.HELD
                        && customerId.equals(seat.getHeldBy())
                        && seat.getHeldUntil() != null
                        && seat.getHeldUntil().isAfter(now));

        if (!allSeatsValid) {
            // Chỉ nhả các ghế vẫn đang HELD bởi chính khách hàng này.
            // Ghế AVAILABLE đã được luồng hết hạn nhả; ghế của người khác không bị đụng tới.
            int restoredSeats = 0;
            Map<UUID, String> redisLocksToRelease = new LinkedHashMap<>();

            for (FlightSeat seat : lockedSeats) {
                if (seat.getStatus() == SeatStatus.HELD && customerId.equals(seat.getHeldBy())) {
                    seat.setStatus(SeatStatus.AVAILABLE);
                    seat.setHeldBy(null);
                    seat.setHeldUntil(null);
                    restoredSeats++;
                    redisLocksToRelease.put(seat.getId(), customerId);
                }
            }

            flightSeatRepository.saveAll(lockedSeats);
            if (flight.getAvailableSeats() != null && restoredSeats > 0) {
                int restored = Math.min(flight.getTotalSeats(), flight.getAvailableSeats() + restoredSeats);
                flight.setAvailableSeats(restored);
                flightRepository.save(flight);
            }

            booking.setStatus(BookingStatus.CANCELLED);
            bookingRepository.save(booking);
            releaseRedisLocksAfterCommit(flightId, redisLocksToRelease);
            return BookingConfirmationResult.SEAT_UNAVAILABLE;
        }

        for (FlightSeat seat : lockedSeats) {
            seat.setStatus(SeatStatus.BOOKED);
            seat.setHeldBy(null);
            seat.setHeldUntil(null);
        }
        flightSeatRepository.saveAll(lockedSeats);

        booking.setStatus(BookingStatus.CONFIRMED);
        bookingRepository.save(booking);

        Map<UUID, String> redisLocksToRelease = new LinkedHashMap<>();
        for (UUID seatId : seatIds) {
            redisLocksToRelease.put(seatId, customerId);
        }
        releaseRedisLocksAfterCommit(flightId, redisLocksToRelease);

        return BookingConfirmationResult.CONFIRMED;
    }

    /** Hủy Booking. Nếu có Payment, thứ tự khóa bắt buộc là Booking -> Payment -> Flight -> Seat. */
    @Transactional
    public void cancelBooking(UUID bookingId, String userId) {
        Booking booking = bookingRepository.findByIdForUpdate(bookingId)
                .orElseThrow(() -> ApiException.notFound("Không tìm thấy booking"));

        if (!booking.getUser().getId().toString().equals(userId)) {
            throw ApiException.unauthorized("Bạn không có quyền hủy booking này");
        }
        if (booking.getStatus() != BookingStatus.PENDING
                && booking.getStatus() != BookingStatus.CONFIRMED) {
            throw ApiException.badRequest("Booking ở trạng thái " + booking.getStatus() + " không thể hủy");
        }

        boolean wasConfirmed = booking.getStatus() == BookingStatus.CONFIRMED;
        if (wasConfirmed) {
            boolean refundable = booking.getSeats().stream()
                    .allMatch(bs -> bs.getFlightSeat().isAllowRefund());
            if (!refundable) {
                throw ApiException.badRequest(
                        "Hạng vé Economy không hỗ trợ tự hoàn hủy vé sau khi đã xuất vé.");
            }
        }

        // Khóa Payment ngay sau Booking, trước khi chạm tới Flight/FlightSeat.
        Payment payment = paymentRepository.findByBookingIdForUpdate(bookingId).orElse(null);

        UUID flightId = booking.getFlight().getId();
        Flight flight = flightRepository.findByIdForUpdate(flightId).orElse(null);

        List<UUID> seatIds = booking.getSeats().stream()
                .map(bs -> bs.getFlightSeat().getId())
                .distinct()
                .sorted()
                .toList();
        List<FlightSeat> lockedSeats = seatIds.isEmpty()
                ? List.of()
                : flightSeatRepository.findByIdInForUpdate(seatIds);

        booking.setStatus(BookingStatus.CANCELLED);

        int restoredSeats = 0;
        Map<UUID, String> redisLocksToRelease = new LinkedHashMap<>();
        for (FlightSeat seat : lockedSeats) {
            boolean heldByThisUser = seat.getStatus() == SeatStatus.HELD
                    && userId.equals(seat.getHeldBy());
            boolean wasBookedByThisBooking = wasConfirmed && seat.getStatus() == SeatStatus.BOOKED;

            if (heldByThisUser || wasBookedByThisBooking) {
                seat.setStatus(SeatStatus.AVAILABLE);
                seat.setHeldBy(null);
                seat.setHeldUntil(null);
                restoredSeats++;
                redisLocksToRelease.put(seat.getId(), userId);
            }
        }
        flightSeatRepository.saveAll(lockedSeats);

        if (flight != null && flight.getAvailableSeats() != null && restoredSeats > 0) {
            int restored = Math.min(flight.getTotalSeats(), flight.getAvailableSeats() + restoredSeats);
            flight.setAvailableSeats(restored);
            flightRepository.save(flight);
        }

        if (payment != null) {
            if (payment.getStatus() == PaymentStatus.PAID) {
                payment.setStatus(PaymentStatus.REFUND_REQUIRED);
                paymentRepository.save(payment);

                Transaction refundTxn = new Transaction();
                refundTxn.setBooking(booking);
                refundTxn.setAmount(payment.getAmount());
                refundTxn.setPaymentMethod(payment.getProvider());
                refundTxn.setStatus(TransactionStatus.REFUND);
                refundTxn.setGatewayTxnId(payment.getGatewayTransactionId());
                refundTxn.setRawLog("Khách hàng yêu cầu hủy & hoàn tiền vé PNR " + booking.getPnrCode());
                transactionRepository.save(refundTxn);
            } else if (payment.getStatus() == PaymentStatus.PENDING) {
                payment.setStatus(PaymentStatus.EXPIRED);
                paymentRepository.save(payment);
            }
        }

        bookingRepository.save(booking);
        releaseRedisLocksAfterCommit(flightId, redisLocksToRelease);
    }

    @Transactional
    public void releaseSeatHold(String userId, UUID flightId, UUID seatId) {
        FlightSeat seat = flightSeatRepository.findByIdForUpdate(seatId)
                .orElseThrow(() -> ApiException.notFound("Không tìm thấy ghế"));

        if (!seat.getFlight().getId().equals(flightId)) {
            throw ApiException.badRequest("Ghế không thuộc chuyến bay này");
        }

        if (seat.getStatus() == SeatStatus.HELD && userId.equals(seat.getHeldBy())) {
            seat.setStatus(SeatStatus.AVAILABLE);
            seat.setHeldBy(null);
            seat.setHeldUntil(null);
            flightSeatRepository.save(seat);

            Map<UUID, String> redisLocksToRelease = new LinkedHashMap<>();
            redisLocksToRelease.put(seatId, userId);
            releaseRedisLocksAfterCommit(flightId, redisLocksToRelease);
        }
    }

    @Transactional(readOnly = true)
    public List<BookingDetailResponse> getUserBookings(String userId) {
        UUID userUuid = parseUuid(userId, "userId không hợp lệ");
        return bookingRepository.findByUserIdOrderByCreatedAtDesc(userUuid).stream()
                .map(b -> new BookingDetailResponse(b, paymentRepository.findByBookingId(b.getId()).orElse(null)))
                .toList();
    }

    @Transactional(readOnly = true)
    public BookingDetailResponse lookupBookingByPnr(String pnrCode, String email) {
        Booking booking = bookingRepository.findByPnrCodeIgnoreCase(pnrCode.trim())
                .orElseThrow(() -> ApiException.notFound("Không tìm thấy mã đặt chỗ: " + pnrCode));

        if (!booking.getUser().getEmail().equalsIgnoreCase(email.trim())) {
            throw ApiException.badRequest("Email không khớp với mã đặt chỗ đã nhập");
        }

        Payment payment = paymentRepository.findByBookingId(booking.getId()).orElse(null);
        return new BookingDetailResponse(booking, payment);
    }

    /**
     * Chỉ giải phóng Redis sau khi transaction DB commit thành công.
     * Tránh trường hợp Redis đã nhả nhưng transaction DB rollback.
     */
    private void releaseRedisLocksAfterCommit(UUID flightId, Map<UUID, String> seatOwners) {
        if (seatOwners == null || seatOwners.isEmpty()) {
            return;
        }

        Map<UUID, String> locks = new LinkedHashMap<>(seatOwners);
        Runnable release = () -> locks.forEach((seatId, ownerId) -> {
            try {
                redisLockService.releaseSeatLock(flightId.toString(), seatId.toString(), ownerId);
            } catch (RuntimeException ignored) {
                // Redis lock vẫn có TTL; lỗi nhả lock không được làm sai trạng thái DB đã commit.
            }
        });

        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            release.run();
            return;
        }

        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                release.run();
            }
        });
    }

    private UUID parseUuid(String raw, String errorMessage) {
        try {
            return UUID.fromString(raw);
        } catch (Exception ex) {
            throw ApiException.badRequest(errorMessage);
        }
    }

    private LocalDate parseDob(String dob) {
        try {
            return LocalDate.parse(dob);
        } catch (DateTimeParseException ex) {
            throw ApiException.badRequest("Ngày sinh phải theo định dạng YYYY-MM-DD");
        }
    }
}
