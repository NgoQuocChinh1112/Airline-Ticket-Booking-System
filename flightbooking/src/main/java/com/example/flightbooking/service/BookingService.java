package com.example.flightbooking.service;

import com.example.flightbooking.dto.*;
import com.example.flightbooking.entity.*;
import com.example.flightbooking.exception.ApiException;
import com.example.flightbooking.exception.SeatUnavailableAfterPaymentException;
import com.example.flightbooking.repository.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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
    private final CacheInvalidationService cacheInvalidationService;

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
                          @Value("${app.seat-hold-seconds}") long holdSeconds,
                          CacheInvalidationService cacheInvalidationService) {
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
        this.cacheInvalidationService = cacheInvalidationService;
    }

    @Transactional
    public FlightSeat holdSeat(String userId, HoldSeatRequest req) {
        UUID flightId = parseUuid(req.getFlightId(), "flightId không hợp lệ");
        UUID seatId = parseUuid(req.getSeatId(), "seatId không hợp lệ");

        boolean locked = redisLockService.acquireSeatLock(req.getFlightId(), req.getSeatId(), userId, holdSeconds);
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

            if (seat.getStatus() == SeatStatus.HELD && seat.getHeldUntil() != null && seat.getHeldUntil().isAfter(now)) {
                if (!userId.equals(seat.getHeldBy())) {
                    throw ApiException.badRequest("Ghế đang được giữ bởi người dùng khác");
                }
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
            seat.setHeldUntil(newExpiry);

            FlightSeat savedSeat = flightSeatRepository.save(seat);
            // Ghế chuyển sang HELD, cần cập nhật kết quả tìm kiếm và giá vé.
            cacheInvalidationService.evictFlightReadCachesAfterCommit();
            return savedSeat;
        } catch (RuntimeException ex) {
            redisLockService.releaseSeatLock(req.getFlightId(), req.getSeatId(), userId);
            throw ex;
        }
    }

    @Transactional
    public Booking createBooking(String userId, CreateBookingRequest req) {
        Booking booking = buildAndSaveSingleLeg(userId, req, null);
        if (req.getVoucherCode() != null && !req.getVoucherCode().isBlank()) {
            BigDecimal discount = voucherService.applyAndConsumeVoucher(
                    req.getVoucherCode(), booking.getTotalPrice());
            booking.setVoucherCode(req.getVoucherCode().trim().toUpperCase());
            booking.setDiscountAmount(discount);
            booking.setTotalPrice(
                    booking.getTotalPrice().subtract(discount).max(BigDecimal.ZERO));
            booking = bookingRepository.save(booking);
        }
        // Đảm bảo Cache được xóa nếu quá trình tạo Booking làm thay đổi tình trạng ghế.
        cacheInvalidationService.evictFlightReadCachesAfterCommit();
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
        // Xóa Cache sau khi hoàn thành việc tạo cả hai chặng.
        cacheInvalidationService.evictFlightReadCachesAfterCommit();

        return new RoundTripBookingResponse(groupCode, outbound, returnLeg);
    }

    private Booking buildAndSaveSingleLeg(String userId, CreateBookingRequest req, String groupCode) {
        UUID userUuid = parseUuid(userId, "userId không hợp lệ");
        UUID flightUuid = parseUuid(req.getFlightId(), "flightId không hợp lệ");

        if (req.getSeatIds().size() != req.getPassengers().size()) {
            throw ApiException.badRequest("Số lượng ghế và thông tin hành khách phải bằng nhau");
        }

        List<UUID> seatUuids = req.getSeatIds().stream()
                .map(id -> parseUuid(id, "seatId không hợp lệ: " + id))
                .distinct()
                .toList();

        if (seatUuids.size() != req.getSeatIds().size()) {
            throw ApiException.badRequest("Danh sách ghế bị trùng lặp");
        }

        User user = userRepository.findById(userUuid)
                .orElseThrow(() -> ApiException.notFound("Không tìm thấy người dùng"));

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
                    || seat.getHeldUntil().isBefore(now)) {
                throw ApiException.badRequest("Ghế " + seat.getSeatNumber() + " đã hết thời gian giữ chỗ hoặc không thuộc về bạn");
            }
        }

        BigDecimal multiplier = pricingService.calculateMultiplier(flight.getId());
        BigDecimal totalPrice = BigDecimal.ZERO;
        for (FlightSeat seat : seats) {
            BigDecimal actualSeatPrice = seat.getPrice().multiply(multiplier).setScale(0, RoundingMode.HALF_UP);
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
            BookingSeat bs = new BookingSeat();
            bs.setBooking(booking);
            bs.setFlightSeat(seat);
            booking.getSeats().add(bs);

            PassengerDto pDto = seatIdToPassenger.get(seat.getId().toString());
            Passenger passenger = new Passenger();
            passenger.setBooking(booking);
            passenger.setFullName(pDto.getFullName().trim());
            passenger.setPassportNumber(pDto.getPassportNumber().trim());
            passenger.setDob(parseDob(pDto.getDob()));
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

    @Transactional(
            noRollbackFor = SeatUnavailableAfterPaymentException.class
    )
    public Booking confirmBooking(UUID bookingId) {
        Booking booking = bookingRepository.findById(bookingId)
                .orElseThrow(() -> ApiException.notFound("Không tìm thấy booking"));

        if (booking.getStatus() == BookingStatus.CONFIRMED) {
            return booking;
        }

        if (booking.getStatus() != BookingStatus.PENDING && booking.getStatus() != BookingStatus.EXPIRED) {
            throw ApiException.badRequest("Booking đang ở trạng thái " + booking.getStatus() + ", không thể xác nhận");
        }

        String customerId = booking.getUser().getId().toString();
        List<UUID> seatIds = booking.getSeats().stream()
                .map(bs -> bs.getFlightSeat().getId())
                .toList();

        List<FlightSeat> lockedSeats = flightSeatRepository.findByIdInForUpdate(seatIds);

        for (FlightSeat seat : lockedSeats) {
            boolean heldByThisCustomer = seat.getStatus() == SeatStatus.HELD && customerId.equals(seat.getHeldBy());
            boolean releasedAndStillAvailable = seat.getStatus() == SeatStatus.AVAILABLE;

            if (!heldByThisCustomer && !releasedAndStillAvailable) {
                throw new SeatUnavailableAfterPaymentException(
                        "Ghế " + seat.getSeatNumber() + " đã hết hạn giữ chỗ và được khách hàng khác đặt"
                );
            }
        }

        if (booking.getStatus() == BookingStatus.EXPIRED) {
            Flight flight = flightRepository.findByIdForUpdate(booking.getFlight().getId()).orElse(null);
            if (flight != null && flight.getAvailableSeats() != null) {
                flight.setAvailableSeats(Math.max(0, flight.getAvailableSeats() - lockedSeats.size()));
                flightRepository.save(flight);
            }
        }

        for (FlightSeat seat : lockedSeats) {
            seat.setStatus(SeatStatus.BOOKED);
            seat.setHeldBy(null);
            seat.setHeldUntil(null);
            flightSeatRepository.save(seat);

            redisLockService.releaseSeatLock(
                    booking.getFlight().getId().toString(),
                    seat.getId().toString(),
                    customerId
            );
        }

        booking.setStatus(BookingStatus.CONFIRMED);
        Booking savedBooking = bookingRepository.save(booking);
        // Xóa Cache sau khi trạng thái ghế và Booking được cập nhật.
        cacheInvalidationService.evictFlightReadCachesAfterCommit();
        return savedBooking;
    }

    @Transactional(
            noRollbackFor = SeatUnavailableAfterPaymentException.class
    )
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
    public void cancelBookingsForPaymentRefund(UUID bookingId) {
        Booking primary = bookingRepository.findById(bookingId)
                .orElseThrow(() -> ApiException.notFound("Không tìm thấy booking"));

        List<Booking> targetBookings;

        String groupCode = primary.getBookingGroupCode();

        if (groupCode != null && !groupCode.isBlank()) {
            targetBookings =
                    bookingRepository.findByBookingGroupCodeOrderByCreatedAtAsc(groupCode);
        } else {
            targetBookings = List.of(primary);
        }

        for (Booking target : targetBookings) {
            boolean wasConfirmed =
                    target.getStatus() == BookingStatus.CONFIRMED;

            String customerId = target.getUser().getId().toString();

            List<UUID> seatIds = target.getSeats().stream()
                    .map(bs -> bs.getFlightSeat().getId())
                    .toList();

            List<FlightSeat> lockedSeats =
                    flightSeatRepository.findByIdInForUpdate(seatIds);

            int releasedCount = 0;

            for (FlightSeat seat : lockedSeats) {
                boolean heldByCustomer =
                        seat.getStatus() == SeatStatus.HELD
                                && customerId.equals(seat.getHeldBy());

                boolean bookedByThisBooking =
                        seat.getStatus() == SeatStatus.BOOKED
                                && wasConfirmed;

                if (heldByCustomer || bookedByThisBooking) {
                    seat.setStatus(SeatStatus.AVAILABLE);
                    seat.setHeldBy(null);
                    seat.setHeldUntil(null);

                    flightSeatRepository.save(seat);
                    releasedCount++;
                }

                redisLockService.releaseSeatLock(
                        target.getFlight().getId().toString(),
                        seat.getId().toString(),
                        customerId
                );
            }

            // Chỉ cộng lại số ghế thực sự được giải phóng.
            if (releasedCount > 0) {
                Flight flight = flightRepository
                        .findByIdForUpdate(target.getFlight().getId())
                        .orElse(null);

                if (flight != null && flight.getAvailableSeats() != null) {
                    flight.setAvailableSeats(
                            Math.min(
                                    flight.getTotalSeats(),
                                    flight.getAvailableSeats() + releasedCount
                            )
                    );

                    flightRepository.save(flight);
                }
            }

            target.setStatus(BookingStatus.CANCELLED);
            bookingRepository.save(target);
        }

        cacheInvalidationService.evictFlightReadCachesAfterCommit();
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
        Booking booking = bookingRepository.findById(bookingId)
                .orElseThrow(() -> ApiException.notFound("Không tìm thấy booking"));

        if (!booking.getUser().getId().toString().equals(userId)) {
            throw ApiException.unauthorized("Bạn không có quyền hủy booking này");
        }

        if (booking.getStatus() != BookingStatus.PENDING && booking.getStatus() != BookingStatus.CONFIRMED) {
            throw ApiException.badRequest("Booking ở trạng thái " + booking.getStatus() + " không thể hủy");
        }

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

        for (Booking target : targetBookings) {
            boolean wasConfirmed = target.getStatus() == BookingStatus.CONFIRMED;
            target.setStatus(BookingStatus.CANCELLED);

            List<UUID> seatIds = target.getSeats().stream()
                    .map(bs -> bs.getFlightSeat().getId())
                    .toList();
            List<FlightSeat> lockedSeats = flightSeatRepository.findByIdInForUpdate(seatIds);

            for (FlightSeat seat : lockedSeats) {
                if ((seat.getStatus() == SeatStatus.HELD && userId.equals(seat.getHeldBy()))
                        || (wasConfirmed && seat.getStatus() == SeatStatus.BOOKED)) {
                    seat.setStatus(SeatStatus.AVAILABLE);
                    seat.setHeldBy(null);
                    seat.setHeldUntil(null);
                    flightSeatRepository.save(seat);
                }
                redisLockService.releaseSeatLock(
                        target.getFlight().getId().toString(),
                        seat.getId().toString(),
                        userId
                );
            }

            Flight flight = flightRepository.findByIdForUpdate(target.getFlight().getId()).orElse(null);
            if (flight != null && flight.getAvailableSeats() != null) {
                int restored = Math.min(flight.getTotalSeats(), flight.getAvailableSeats() + target.getSeats().size());
                flight.setAvailableSeats(restored);
                flightRepository.save(flight);
            }

            bookingRepository.save(target);
        }

        Payment payment = resolvePaymentForBooking(booking);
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
        // Ghế có thể đã được giải phóng về AVAILABLE.
        cacheInvalidationService.evictFlightReadCachesAfterCommit();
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

            redisLockService.releaseSeatLock(flightId.toString(), seatId.toString(), userId);
            // Ghế đã trở lại AVAILABLE.
            cacheInvalidationService.evictFlightReadCachesAfterCommit();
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