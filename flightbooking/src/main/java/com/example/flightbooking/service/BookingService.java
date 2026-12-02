package com.example.flightbooking.service;

import com.example.flightbooking.dto.*;
import com.example.flightbooking.entity.*;
import com.example.flightbooking.exception.ApiException;
import com.example.flightbooking.exception.SeatUnavailableAfterPaymentException;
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
    private final VoucherService voucherService;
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
                          VoucherService voucherService,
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
        this.voucherService = voucherService;
        this.holdSeconds = holdSeconds;
    }

    /** BƯỚC 1: Giữ ghế tạm thời */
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
            if (seat.getFlight().getDepartureTime().isBefore(now)) {
                throw ApiException.badRequest("Chuyến bay đã khởi hành, không thể giữ ghế");
            }
            if (seat.getStatus() == SeatStatus.BOOKED) {
                throw ApiException.badRequest("Ghế đã được đặt chính thức");
            }

            if (seat.getStatus() == SeatStatus.HELD
                    && seat.getHeldUntil() != null
                    && seat.getHeldUntil().isAfter(now)
                    && !userId.equals(seat.getHeldBy())) {
                throw ApiException.badRequest("Ghế đang được giữ bởi người dùng khác");
            }

            Instant newExpiry = now.plusSeconds(holdSeconds);
            List<FlightSeat> allFlightSeats = flightSeatRepository.findByFlightIdOrderBySeatNumberAsc(flightId);
            for (FlightSeat existingSeat : allFlightSeats) {
                if (!existingSeat.getId().equals(seatId)
                        && existingSeat.getStatus() == SeatStatus.HELD
                        && userId.equals(existingSeat.getHeldBy())
                        && existingSeat.getHeldUntil() != null
                        && existingSeat.getHeldUntil().isAfter(now)) {
                    existingSeat.setHeldUntil(newExpiry);
                    flightSeatRepository.save(existingSeat);
                }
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

    /** BƯỚC 2: Tạo Booking PENDING (bao gồm ghế, hành khách và dịch vụ bổ trợ) */
    @Transactional
    public Booking createBooking(String userId, CreateBookingRequest req) {
        Booking booking = buildAndSaveSingleLeg(userId, req, null);
        if (req.getVoucherCode() != null && !req.getVoucherCode().isBlank()) {
            BigDecimal discount = voucherService.applyAndConsumeVoucher(req.getVoucherCode(), booking.getTotalPrice());
            booking.setVoucherCode(req.getVoucherCode().trim().toUpperCase());
            booking.setDiscountAmount(discount);
            booking.setTotalPrice(booking.getTotalPrice().subtract(discount).max(BigDecimal.ZERO));
            booking = bookingRepository.save(booking);
        }
        return booking;
    }

    @Transactional
    public RoundTripBookingResponse createRoundTripBooking(String userId, CreateRoundTripBookingRequest req) {
        String groupCode = "RT" + UUID.randomUUID().toString().replace("-", "").substring(0, 6).toUpperCase();

        Booking outbound = buildAndSaveSingleLeg(userId, req.getOutbound(), groupCode);
        Booking returnLeg = buildAndSaveSingleLeg(userId, req.getReturnLeg(), groupCode);

        BigDecimal combined = outbound.getTotalPrice().add(returnLeg.getTotalPrice());
        if (req.getVoucherCode() != null && !req.getVoucherCode().isBlank()) {
            BigDecimal discount = voucherService.applyAndConsumeVoucher(req.getVoucherCode(), combined);
            String cleanCode = req.getVoucherCode().trim().toUpperCase();
            outbound.setVoucherCode(cleanCode);
            outbound.setDiscountAmount(discount);
            outbound.setTotalPrice(outbound.getTotalPrice().subtract(discount).max(BigDecimal.ZERO));
            outbound = bookingRepository.save(outbound);
        }

        return new RoundTripBookingResponse(groupCode, outbound, returnLeg);
    }

    private Booking buildAndSaveSingleLeg(String userId, CreateBookingRequest req, String groupCode) {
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

        Instant now = Instant.now();
        if (flight.getOperationalStatus() == FlightOperationalStatus.CANCELLED
                || flight.getOperationalStatus() == FlightOperationalStatus.DEPARTED
                || flight.getDepartureTime().isBefore(now)) {
            throw ApiException.badRequest("Chuyến bay " + flight.getFlightNumber() + " hiện không nhận đặt chỗ");
        }

        // Tự động hủy đơn PENDING cũ chưa thanh toán của cùng user trên cùng chuyến bay để tránh lặp dòng
        Set<UUID> newSeatSet = new HashSet<>(seatUuids);
        List<Booking> previousPending = bookingRepository.findByUserIdOrderByCreatedAtDesc(userUuid).stream()
                .filter(b -> b.getStatus() == BookingStatus.PENDING && b.getFlight().getId().equals(flightUuid))
                .toList();

        for (Booking oldBooking : previousPending) {
            oldBooking.setStatus(BookingStatus.CANCELLED);
            bookingRepository.save(oldBooking);

            for (BookingSeat oldBs : oldBooking.getSeats()) {
                FlightSeat oldSeat = oldBs.getFlightSeat();
                if (!newSeatSet.contains(oldSeat.getId())
                        && oldSeat.getStatus() == SeatStatus.HELD
                        && userId.equals(oldSeat.getHeldBy())) {
                    oldSeat.setStatus(SeatStatus.AVAILABLE);
                    oldSeat.setHeldBy(null);
                    oldSeat.setHeldUntil(null);
                    flightSeatRepository.save(oldSeat);
                    redisLockService.releaseSeatLock(flightUuid.toString(), oldSeat.getId().toString(), userId);
                }
            }

            if (flight.getAvailableSeats() != null) {
                int restored = Math.min(flight.getTotalSeats(), flight.getAvailableSeats() + oldBooking.getSeats().size());
                flight.setAvailableSeats(restored);
            }

            Payment oldPayment = resolvePaymentForBooking(oldBooking);
            if (oldPayment != null && oldPayment.getStatus() == PaymentStatus.PENDING) {
                oldPayment.setStatus(PaymentStatus.EXPIRED);
                paymentRepository.save(oldPayment);
            }
        }

        List<FlightSeat> seats = flightSeatRepository.findByIdInForUpdate(seatUuids);
        List<FlightSeat> seats = seatUuids.isEmpty()
                ? List.of()
                : flightSeatRepository.findByIdInForUpdate(seatUuids);
        if (seats.size() != seatUuids.size()) {
            throw ApiException.badRequest("Danh sách ghế không hợp lệ");
        }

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
        booking.setBookingGroupCode(groupCode);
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
    public void confirmBookingGroup(String groupCode) {
        List<Booking> legs = bookingRepository.findByBookingGroupCodeOrderByCreatedAtAsc(groupCode);
        if (legs.isEmpty()) {
            throw ApiException.notFound("Không tìm thấy hồ sơ khứ hồi: " + groupCode);
        }

        for (Booking leg : legs) {
            if (leg.getStatus() == BookingStatus.CONFIRMED) continue;
            if (leg.getStatus() != BookingStatus.PENDING && leg.getStatus() != BookingStatus.EXPIRED) {
                throw ApiException.badRequest("Booking " + leg.getPnrCode() + " đang ở trạng thái " + leg.getStatus() + ", không thể xác nhận");
            }
            String customerId = leg.getUser().getId().toString();
            List<UUID> seatIds = leg.getSeats().stream()
                    .map(bs -> bs.getFlightSeat().getId())
                    .toList();
            List<FlightSeat> lockedSeats = flightSeatRepository.findByIdInForUpdate(seatIds);
            for (FlightSeat seat : lockedSeats) {
                boolean heldByThisCustomer = seat.getStatus() == SeatStatus.HELD && customerId.equals(seat.getHeldBy());
                boolean releasedAndStillAvailable = seat.getStatus() == SeatStatus.AVAILABLE;
                if (!heldByThisCustomer && !releasedAndStillAvailable) {
                    throw new SeatUnavailableAfterPaymentException(
                            "Ghế " + seat.getSeatNumber() + " (" + leg.getFlight().getFlightNumber() + ") đã hết hạn giữ chỗ và được khách hàng khác đặt"
                    );
                }
            }
        }

        for (Booking leg : legs) {
            confirmBooking(leg.getId());
        }
    }

    @Transactional
    public BookingDetailResponse checkInBooking(UUID bookingId, String userId) {
        Booking booking = bookingRepository.findById(bookingId)
                .orElseThrow(() -> ApiException.notFound("Không tìm thấy hồ sơ đặt chỗ"));

        if (!booking.getUser().getId().toString().equals(userId)) {
            throw ApiException.unauthorized("Bạn không có quyền làm thủ tục cho vé này");
        }
        if (booking.getStatus() != BookingStatus.CONFIRMED) {
            throw ApiException.badRequest("Chỉ có thể làm thủ tục trực tuyến cho vé đã thanh toán (CONFIRMED)");
        }
        if (booking.getFlight().getOperationalStatus() == FlightOperationalStatus.CANCELLED
                || booking.getFlight().getOperationalStatus() == FlightOperationalStatus.DEPARTED) {
            throw ApiException.badRequest("Chuyến bay đã cất cánh hoặc bị hủy, không thể làm thủ tục trực tuyến");
        }
        if (!booking.isCheckedIn()) {
            booking.setCheckedIn(true);
            booking.setCheckedInAt(Instant.now());
            booking = bookingRepository.save(booking);
        }

        Payment payment = resolvePaymentForBooking(booking);
        return new BookingDetailResponse(booking, payment);
    }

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
        List<Booking> targetBookings = (booking.getBookingGroupCode() != null && !booking.getBookingGroupCode().isBlank())
                ? bookingRepository.findByBookingGroupCodeOrderByCreatedAtAsc(booking.getBookingGroupCode()).stream()
                    .filter(b -> b.getStatus() == BookingStatus.PENDING || b.getStatus() == BookingStatus.CONFIRMED)
                    .toList()
                : List.of(booking);

        for (Booking target : targetBookings) {
            if (target.getStatus() == BookingStatus.CONFIRMED) {
                boolean refundable = target.getSeats().stream()
                        .allMatch(bs -> bs.getFlightSeat().isAllowRefund());
                if (!refundable) {
                    throw ApiException.badRequest("Hạng vé Economy không hỗ trợ tự hoàn hủy vé sau khi đã xuất vé.");
                }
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
                refundTxn.setBooking(payment.getBooking());
                refundTxn.setAmount(payment.getAmount());
                refundTxn.setPaymentMethod(payment.getProvider());
                refundTxn.setStatus(TransactionStatus.REFUND);
                refundTxn.setGatewayTxnId(payment.getGatewayTransactionId());
                refundTxn.setRawLog("Khách hàng yêu cầu hủy & hoàn tiền vé "
                        + (booking.getBookingGroupCode() != null ? booking.getBookingGroupCode() : booking.getPnrCode()));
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
                .filter(b -> b.getStatus() == BookingStatus.PENDING || b.getStatus() == BookingStatus.CONFIRMED)
                .map(b -> new BookingDetailResponse(b, resolvePaymentForBooking(b)))
                .toList();
    }

    @Transactional(readOnly = true)
    public BookingDetailResponse lookupBookingByPnr(String pnrCode, String email) {
        Booking booking = bookingRepository.findByPnrCodeIgnoreCase(pnrCode.trim())
                .orElseThrow(() -> ApiException.notFound("Không tìm thấy mã đặt chỗ: " + pnrCode));

        if (!booking.getUser().getEmail().equalsIgnoreCase(email.trim())) {
            throw ApiException.badRequest("Email không khớp với mã đặt chỗ đã nhập");
        }

        return new BookingDetailResponse(booking, resolvePaymentForBooking(booking));
    }

    public Payment resolvePaymentForBooking(Booking booking) {
        return paymentRepository.findByBookingId(booking.getId())
                .orElseGet(() -> booking.getBookingGroupCode() != null
                        ? paymentRepository.findByBookingGroupCode(booking.getBookingGroupCode()).orElse(null)
                        : null);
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
            return LocalDate.parse(dob.trim());
        } catch (DateTimeParseException ex) {
            throw ApiException.badRequest("Ngày sinh phải theo định dạng YYYY-MM-DD");
        }
    }
}