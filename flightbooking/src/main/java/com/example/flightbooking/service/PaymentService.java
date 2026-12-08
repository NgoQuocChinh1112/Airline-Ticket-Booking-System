package com.example.flightbooking.service;

import com.example.flightbooking.dto.CreatePaymentRequest;
import com.example.flightbooking.dto.PaymentResponse;
import com.example.flightbooking.entity.*;
import com.example.flightbooking.exception.ApiException;
import com.example.flightbooking.exception.SeatUnavailableAfterPaymentException;
import com.example.flightbooking.repository.BookingRepository;
import com.example.flightbooking.repository.PaymentIdempotencyRecordRepository;
import com.example.flightbooking.repository.PaymentRepository;
import com.example.flightbooking.repository.TransactionRepository;
import com.example.flightbooking.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.*;

@Service
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);

    private final PaymentRepository paymentRepository;
    private final BookingRepository bookingRepository;
    private final TransactionRepository transactionRepository;
    private final BookingService bookingService;
    private final VnPayService vnPayService;
    private final SkyPayGatewayService skyPayGatewayService;
    private final UserRepository userRepository;
    private final PaymentIdempotencyRecordRepository idempotencyRecordRepository;
    private final JsonMapper objectMapper;

    public PaymentService(
            PaymentRepository paymentRepository,
            BookingRepository bookingRepository,
            TransactionRepository transactionRepository,
            BookingService bookingService,
            VnPayService vnPayService,
            SkyPayGatewayService skyPayGatewayService,
            UserRepository userRepository,
            PaymentIdempotencyRecordRepository idempotencyRecordRepository,
            JsonMapper objectMapper
    ) {
        this.paymentRepository = paymentRepository;
        this.bookingRepository = bookingRepository;
        this.transactionRepository = transactionRepository;
        this.bookingService = bookingService;
        this.vnPayService = vnPayService;
        this.skyPayGatewayService = skyPayGatewayService;
        this.userRepository = userRepository;
        this.idempotencyRecordRepository = idempotencyRecordRepository;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public PaymentResponse createVnPayPayment(
            String userId,
            CreatePaymentRequest request,
            String clientIp,
            String idempotencyKey
    ) {
        if (idempotencyKey == null || idempotencyKey.isBlank()
                || idempotencyKey.trim().length() > 128) {
            throw ApiException.badRequest("Idempotency-Key không hợp lệ");
        }
        if (userId == null || userId.isBlank()) {
            throw ApiException.badRequest("userId không hợp lệ");
        }

        UUID userUuid;
        try {
            userUuid = UUID.fromString(userId);
        } catch (IllegalArgumentException ex) {
            throw ApiException.badRequest("userId không hợp lệ");
        }

        String normalizedKey = idempotencyKey.trim();
        String provider = resolveProvider(request);
        String requestHash = calculateRequestHash(request, provider);

        userRepository.findByIdForUpdate(userUuid)
                .orElseThrow(() -> ApiException.notFound("Không tìm thấy người dùng"));

        PaymentIdempotencyRecord existingRecord = idempotencyRecordRepository
                .findByUserIdAndIdempotencyKey(userUuid, normalizedKey)
                .orElse(null);

        if (existingRecord != null) {
            if (!MessageDigest.isEqual(
                    existingRecord.getRequestHash().getBytes(StandardCharsets.US_ASCII),
                    requestHash.getBytes(StandardCharsets.US_ASCII))) {
                throw ApiException.conflict(
                        "Idempotency-Key đã được sử dụng cho một yêu cầu thanh toán khác"
                );
            }
            return replayPaymentResponse(existingRecord);
        }

        PaymentResponse response = createPaymentInternal(userId, request, clientIp, provider);

        PaymentIdempotencyRecord record = new PaymentIdempotencyRecord();
        record.setUserId(userUuid);
        record.setIdempotencyKey(normalizedKey);
        record.setRequestHash(requestHash);
        try {
            record.setResponseJson(objectMapper.writeValueAsString(response));
        } catch (JacksonException ex) {
            throw new IllegalStateException("Không thể lưu phản hồi Idempotency", ex);
        }
        idempotencyRecordRepository.save(record);

        return response;
    }

    private String resolveProvider(CreatePaymentRequest request) {
        if (request != null && request.getProvider() != null
                && "VNPAY".equalsIgnoreCase(request.getProvider().trim())) {
            return "VNPAY";
        }
        return "SKYPAY";
    }

    private String buildCheckoutUrl(Payment payment, String clientIp, String provider) {
        if ("VNPAY".equals(provider)) {
            return vnPayService.createPaymentUrl(payment, clientIp);
        }
        return skyPayGatewayService.createCheckoutUrl(payment);
    }

    private PaymentResponse createPaymentInternal(
            String userId,
            CreatePaymentRequest request,
            String clientIp,
            String provider
    ) {
        if (request.getBookingGroupCode() != null && !request.getBookingGroupCode().isBlank()) {
            return createGroupPayment(userId, request.getBookingGroupCode().trim(), clientIp, provider);
        }

        if (request.getBookingId() == null || request.getBookingId().isBlank()) {
            throw ApiException.badRequest("Thiếu bookingId hoặc bookingGroupCode");
        }

        UUID bookingId;
        try {
            bookingId = UUID.fromString(request.getBookingId());
        } catch (IllegalArgumentException ex) {
            throw ApiException.badRequest("bookingId không hợp lệ");
        }

        Booking booking = bookingRepository.findById(bookingId)
                .orElseThrow(() -> ApiException.notFound("Không tìm thấy booking"));

        if (!booking.getUser().getId().toString().equals(userId)) {
            throw ApiException.unauthorized("Bạn không có quyền thanh toán booking này");
        }

        if (booking.getStatus() != BookingStatus.PENDING) {
            throw ApiException.badRequest("Booking không còn ở trạng thái chờ thanh toán");
        }

        Payment existingPayment = paymentRepository.findByBookingId(bookingId).orElse(null);

        if (existingPayment != null) {
            if (existingPayment.getStatus() == PaymentStatus.PAID) {
                return new PaymentResponse(existingPayment);
            }

            if (existingPayment.getStatus() != PaymentStatus.PENDING) {
                existingPayment.setPaymentCode(generatePaymentCode());
                existingPayment.setGatewayTransactionId(null);
                existingPayment.setStatus(PaymentStatus.PENDING);
            }

            if (existingPayment.getExpiresAt().isBefore(Instant.now())) {
                existingPayment.setStatus(PaymentStatus.EXPIRED);
                paymentRepository.save(existingPayment);
                throw ApiException.badRequest("Giao dịch đã hết hạn");
            }

            existingPayment.setProvider(provider);
            paymentRepository.save(existingPayment);

            String checkoutUrl = buildCheckoutUrl(existingPayment, clientIp, provider);
            return new PaymentResponse(existingPayment, checkoutUrl);
        }

        Instant expiresAt = booking.getSeats().stream()
                .map(seat -> seat.getFlightSeat().getHeldUntil())
                .filter(Objects::nonNull)
                .min(Instant::compareTo)
                .orElseThrow(() -> ApiException.badRequest("Booking không có ghế đang được giữ"));

        if (expiresAt.isBefore(Instant.now())) {
            throw ApiException.badRequest("Đã hết thời gian giữ ghế, vui lòng chọn ghế lại");
        }

        Payment payment = new Payment();
        payment.setBooking(booking);
        payment.setProvider(provider);
        payment.setAmount(booking.getTotalPrice());
        payment.setPaymentCode(generatePaymentCode());
        payment.setExpiresAt(expiresAt);
        paymentRepository.save(payment);

        saveTransactionLog(booking, payment.getAmount(), provider, TransactionStatus.INIT, null,
                "Khởi tạo thanh toán " + provider + ": " + payment.getPaymentCode());

        String checkoutUrl = buildCheckoutUrl(payment, clientIp, provider);
        return new PaymentResponse(payment, checkoutUrl);
    }

    private PaymentResponse createGroupPayment(String userId, String groupCode, String clientIp, String provider) {
        List<Booking> legs = bookingRepository.findByBookingGroupCodeOrderByCreatedAtAsc(groupCode);
        if (legs.isEmpty()) {
            throw ApiException.notFound("Không tìm thấy hồ sơ khứ hồi: " + groupCode);
        }
        Booking primary = legs.get(0);
        if (!primary.getUser().getId().toString().equals(userId)) {
            throw ApiException.unauthorized("Bạn không có quyền thanh toán hồ sơ này");
        }

        Payment existing = paymentRepository.findByBookingGroupCode(groupCode).orElse(null);
        if (existing != null) {
            if (existing.getStatus() == PaymentStatus.PAID) {
                return new PaymentResponse(existing);
            }
            existing.setProvider(provider);
            paymentRepository.save(existing);
            String checkoutUrl = buildCheckoutUrl(existing, clientIp, provider);
            return new PaymentResponse(existing, checkoutUrl);
        }

        BigDecimal totalGroupAmount = legs.stream()
                .map(Booking::getTotalPrice)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        Instant earliestExpiry = legs.stream()
                .flatMap(b -> b.getSeats().stream())
                .map(s -> s.getFlightSeat().getHeldUntil())
                .filter(Objects::nonNull)
                .min(Instant::compareTo)
                .orElse(Instant.now().plusSeconds(900));

        Payment payment = new Payment();
        payment.setBooking(primary);
        payment.setBookingGroupCode(groupCode);
        payment.setProvider(provider);
        payment.setAmount(totalGroupAmount);
        payment.setPaymentCode(generatePaymentCode());
        payment.setExpiresAt(earliestExpiry);
        paymentRepository.save(payment);

        saveTransactionLog(primary, totalGroupAmount, provider, TransactionStatus.INIT, null,
                "Khởi tạo thanh toán vé khứ hồi nhóm (" + provider + "): " + groupCode);

        String checkoutUrl = buildCheckoutUrl(payment, clientIp, provider);
        return new PaymentResponse(payment, checkoutUrl);
    }

    /**
     * Xử lý xác nhận thanh toán từ giao diện SkyPay Gateway (Test / Giả lập)
     */
    @Transactional
    public Map<String, String> processSkyPayCallback(Map<String, String> payload) {
        String paymentCode = payload.get("txnRef");
        String bankCode = payload.getOrDefault("bankCode", "VIETQR");
        String statusCode = payload.getOrDefault("status", "00");

        if (paymentCode == null || paymentCode.isBlank()) {
            throw ApiException.badRequest("Thiếu mã giao dịch txnRef");
        }

        Payment payment = paymentRepository.findByPaymentCodeForUpdate(paymentCode)
                .orElseThrow(() -> ApiException.notFound("Không tìm thấy giao dịch: " + paymentCode));

        if (payment.getStatus() == PaymentStatus.PAID) {
            String existingTxnNo = payment.getGatewayTransactionId() != null
                    ? payment.getGatewayTransactionId()
                    : "SKY" + System.currentTimeMillis();
            return buildSkyPayResult(payment, existingTxnNo, bankCode, "00");
        }

        String gatewayTxnNo = "SKY" + System.currentTimeMillis();

        if (!"00".equals(statusCode)) {
            payment.setStatus(PaymentStatus.FAILED);
            payment.setGatewayTransactionId(gatewayTxnNo);
            paymentRepository.save(payment);

            saveTransactionLog(payment.getBooking(), payment.getAmount(), "SKYPAY",
                    TransactionStatus.FAILED, gatewayTxnNo,
                    "Khách hàng hủy giao dịch trên SkyPay (" + bankCode + ")");

            return buildSkyPayResult(payment, gatewayTxnNo, bankCode, statusCode);
        }

        if (payment.getExpiresAt().isBefore(Instant.now())) {
            payment.setStatus(PaymentStatus.EXPIRED);
            paymentRepository.save(payment);
            throw ApiException.badRequest("Giao dịch đã hết hạn giữ ghế");
        }

        if (!canAttemptBookingConfirmation(payment)) {
            markPaymentRefundRequired(payment, gatewayTxnNo,
                    "Booking không còn ở trạng thái chờ xác nhận", payload);
            return buildSkyPayResult(payment, gatewayTxnNo, bankCode, "99");
        }

        try {
            if (payment.getBookingGroupCode() != null && !payment.getBookingGroupCode().isBlank()) {
                bookingService.confirmBookingGroup(payment.getBookingGroupCode());
            } else {
                bookingService.confirmBooking(payment.getBooking().getId());
            }

            payment.setStatus(PaymentStatus.PAID);
            payment.setPaidAt(Instant.now());
            payment.setGatewayTransactionId(gatewayTxnNo);
            paymentRepository.save(payment);

            saveTransactionLog(payment.getBooking(), payment.getAmount(), "SKYPAY",
                    TransactionStatus.SUCCESS, gatewayTxnNo,
                    "Thanh toán SkyPay thành công qua ngân hàng " + bankCode);

            return buildSkyPayResult(payment, gatewayTxnNo, bankCode, "00");
        } catch (SeatUnavailableAfterPaymentException ex) {
            markPaymentRefundRequired(payment, gatewayTxnNo, ex.getMessage(), payload);
            return buildSkyPayResult(payment, gatewayTxnNo, bankCode, "99");
        }
    }

    /**
     * Xử lý tự động khi nhận được biến động số dư thật từ Webhook ngân hàng (SePay / Casso)
     */
    @Transactional
    public void confirmRealBankTransfer(
            String paymentCode,
            long receivedAmount,
            String bankGateway,
            String bankTxnId,
            String rawPayload
    ) {
        Payment payment = paymentRepository.findByPaymentCodeForUpdate(paymentCode)
                .orElse(null);

        if (payment == null) {
            log.warn("Webhook nhận được mã giao dịch không tồn tại: {}", paymentCode);
            return;
        }

        if (payment.getStatus() == PaymentStatus.PAID
                || payment.getStatus() == PaymentStatus.REFUND_REQUIRED
                || payment.getStatus() == PaymentStatus.REFUNDED) {
            return;
        }

        long expectedAmount = payment.getAmount().longValue();

        if (receivedAmount < expectedAmount) {
            log.warn("Chuyển khoản thiếu tiền cho đơn {}: nhận {} / yêu cầu {}",
                    paymentCode, receivedAmount, expectedAmount);
            saveTransactionLog(payment.getBooking(), BigDecimal.valueOf(receivedAmount), bankGateway,
                    TransactionStatus.FAILED, bankTxnId,
                    "Chuyển thiếu tiền: Nhận " + receivedAmount + " / Yêu cầu " + expectedAmount + " | " + rawPayload);
            return;
        }

        if (!canAttemptBookingConfirmation(payment)) {
            markPaymentRefundRequired(payment, bankTxnId,
                    "Booking đã hết hạn hoặc bị hủy khi tiền về tài khoản",
                    Map.of("raw", rawPayload));
            return;
        }

        try {
            if (payment.getBookingGroupCode() != null && !payment.getBookingGroupCode().isBlank()) {
                bookingService.confirmBookingGroup(payment.getBookingGroupCode());
            } else {
                bookingService.confirmBooking(payment.getBooking().getId());
            }

            payment.setStatus(PaymentStatus.PAID);
            payment.setPaidAt(Instant.now());
            payment.setGatewayTransactionId(bankTxnId);
            paymentRepository.save(payment);

            saveTransactionLog(payment.getBooking(), BigDecimal.valueOf(receivedAmount), bankGateway,
                    TransactionStatus.SUCCESS, bankTxnId,
                    "Nhận tiền tự động qua ngân hàng " + bankGateway + " | " + rawPayload);

            log.info("Đã tự động xác nhận thanh toán thành công cho đơn {} qua {}", paymentCode, bankGateway);
        } catch (SeatUnavailableAfterPaymentException ex) {
            markPaymentRefundRequired(payment, bankTxnId, ex.getMessage(), Map.of("raw", rawPayload));
        }
    }

    private Map<String, String> buildSkyPayResult(Payment payment, String gatewayTxnNo, String bankCode, String responseCode) {
        Map<String, String> result = new LinkedHashMap<>();
        result.put("merchantId", skyPayGatewayService.getMerchantId());
        result.put("txnRef", payment.getPaymentCode());
        result.put("gatewayTxnNo", gatewayTxnNo);
        result.put("amount", payment.getAmount().toBigInteger().toString());
        result.put("bankCode", bankCode);
        result.put("responseCode", responseCode);
        result.put("paymentStatus", payment.getStatus().name());
        result.put("bookingStatus", payment.getBooking().getStatus().name());
        result.put("paidAt", payment.getPaidAt() != null ? payment.getPaidAt().toString() : "");
        return result;
    }

    private PaymentResponse replayPaymentResponse(PaymentIdempotencyRecord record) {
        try {
            JsonNode savedResponse = objectMapper.readTree(record.getResponseJson());
            JsonNode idNode = savedResponse.get("id");
            if (idNode == null || idNode.isNull() || idNode.asText().isBlank()) {
                throw new IllegalStateException("Phản hồi Idempotency không chứa Payment ID");
            }

            UUID paymentId = UUID.fromString(idNode.asText());
            Payment payment = paymentRepository.findById(paymentId)
                    .orElseThrow(() -> new IllegalStateException(
                            "Bản ghi Idempotency tham chiếu đến Payment không tồn tại: " + paymentId
                    ));

            if (!payment.getBooking().getUser().getId().equals(record.getUserId())) {
                throw new IllegalStateException("Payment không thuộc người dùng của Idempotency record");
            }

            if (payment.getStatus() == PaymentStatus.PENDING) {
                if (!payment.getExpiresAt().isAfter(Instant.now())) {
                    payment.setStatus(PaymentStatus.EXPIRED);
                    paymentRepository.save(payment);
                    return new PaymentResponse(payment);
                }

                JsonNode checkoutUrlNode = savedResponse.get("checkoutUrl");
                if (checkoutUrlNode == null || checkoutUrlNode.isNull()
                        || checkoutUrlNode.asText().isBlank()) {
                    throw new IllegalStateException(
                            "Phản hồi Idempotency không chứa checkoutUrl cho Payment đang chờ"
                    );
                }
                return new PaymentResponse(payment, checkoutUrlNode.asText());
            }

            return new PaymentResponse(payment);
        } catch (JacksonException | IllegalArgumentException ex) {
            throw new IllegalStateException("Không thể khôi phục phản hồi Idempotency", ex);
        }
    }

    private String calculateRequestHash(CreatePaymentRequest request, String provider) {
        if (request == null) {
            throw ApiException.badRequest("Thiếu dữ liệu thanh toán");
        }

        String bookingId = normalize(request.getBookingId());
        String bookingGroupCode = normalize(request.getBookingGroupCode());
        if (bookingId.isEmpty() && bookingGroupCode.isEmpty()) {
            throw ApiException.badRequest("Thiếu bookingId hoặc bookingGroupCode");
        }

        String canonicalRequest = "provider=" + provider + "\n"
                + "bookingId=" + bookingId + "\n"
                + "bookingGroupCode=" + bookingGroupCode;

        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(canonicalRequest.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("Không thể tạo SHA-256 hash", ex);
        }
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim();
    }

    @Transactional
    public PaymentResponse completeSandboxPayment(String userId, String paymentCode) {
        Payment payment = paymentRepository.findByPaymentCode(paymentCode)
                .orElseThrow(() -> ApiException.notFound("Không tìm thấy giao dịch thanh toán"));

        if (!payment.getBooking().getUser().getId().toString().equals(userId)) {
            throw ApiException.unauthorized("Bạn không có quyền thanh toán giao dịch này");
        }

        if (payment.getStatus() == PaymentStatus.PAID) {
            return new PaymentResponse(payment);
        }

        if (payment.getStatus() != PaymentStatus.PENDING) {
            throw ApiException.badRequest("Giao dịch không thể thanh toán");
        }

        if (payment.getExpiresAt().isBefore(Instant.now())) {
            payment.setStatus(PaymentStatus.EXPIRED);
            paymentRepository.save(payment);
            throw ApiException.badRequest("Giao dịch đã hết hạn");
        }

        String sandboxTxnId = "SANDBOX-" + UUID.randomUUID();
        payment.setStatus(PaymentStatus.PAID);
        payment.setPaidAt(Instant.now());
        payment.setGatewayTransactionId(sandboxTxnId);

        if (payment.getBookingGroupCode() != null && !payment.getBookingGroupCode().isBlank()) {
            bookingService.confirmBookingGroup(payment.getBookingGroupCode());
        } else {
            bookingService.confirmBooking(payment.getBooking().getId());
        }

        saveTransactionLog(payment.getBooking(), payment.getAmount(), "SANDBOX",
                TransactionStatus.SUCCESS, sandboxTxnId, "Thanh toán giả lập thành công");

        return new PaymentResponse(paymentRepository.save(payment));
    }

    @Transactional
    public Map<String, String> processVnPayIpn(Map<String, String> parameters) {
        if (!vnPayService.isValidSignature(parameters)) {
            return ipnResponse("97", "Invalid Checksum");
        }

        String paymentCode = parameters.get("vnp_TxnRef");
        String amount = parameters.get("vnp_Amount");
        String transactionNumber = parameters.get("vnp_TransactionNo");
        String responseCode = parameters.get("vnp_ResponseCode");
        String transactionStatus = parameters.get("vnp_TransactionStatus");

        if (paymentCode == null || paymentCode.isBlank()
                || amount == null || amount.isBlank()
                || responseCode == null || responseCode.isBlank()
                || transactionStatus == null || transactionStatus.isBlank()) {
            return ipnResponse("99", "Missing payment data");
        }

        Payment payment = paymentRepository
                .findByPaymentCodeForUpdate(paymentCode)
                .orElse(null);

        if (payment == null) {
            return ipnResponse("01", "Order Not Found");
        }

        String expectedAmount = payment.getAmount()
                .movePointRight(2)
                .toBigIntegerExact()
                .toString();

        if (!expectedAmount.equals(amount)) {
            return ipnResponse("04", "Invalid amount");
        }

        boolean paymentSucceeded = "00".equals(responseCode) && "00".equals(transactionStatus);

        if (payment.getStatus() == PaymentStatus.PAID
                || payment.getStatus() == PaymentStatus.REFUND_REQUIRED
                || payment.getStatus() == PaymentStatus.REFUNDED) {
            return ipnResponse("02", "Order already confirmed");
        }

        if (payment.getStatus() != PaymentStatus.PENDING
                && !(paymentSucceeded
                && (payment.getStatus() == PaymentStatus.FAILED
                || payment.getStatus() == PaymentStatus.EXPIRED))) {
            return ipnResponse("02", "Order already confirmed");
        }

        if (!paymentSucceeded) {
            if (transactionNumber != null && !transactionNumber.isBlank()) {
                payment.setGatewayTransactionId(transactionNumber);
            }
            payment.setStatus(PaymentStatus.FAILED);
            paymentRepository.save(payment);

            saveTransactionLog(payment.getBooking(), payment.getAmount(), "VNPAY",
                    TransactionStatus.FAILED, transactionNumber, parameters.toString());

            return ipnResponse("00", "Confirm Success");
        }

        if (transactionNumber == null || transactionNumber.isBlank()) {
            return ipnResponse("99", "Missing payment data");
        }

        payment.setGatewayTransactionId(transactionNumber);
        payment.setPaidAt(Instant.now());

        if (!canAttemptBookingConfirmation(payment)) {
            markPaymentRefundRequired(payment, transactionNumber,
                    "Booking đã bị hủy hoặc không còn ở trạng thái có thể xác nhận", parameters);
            return ipnResponse("00", "Confirm Success");
        }

        try {
            if (payment.getBookingGroupCode() != null && !payment.getBookingGroupCode().isBlank()) {
                bookingService.confirmBookingGroup(payment.getBookingGroupCode());
            } else {
                bookingService.confirmBooking(payment.getBooking().getId());
            }

            payment.setStatus(PaymentStatus.PAID);
            paymentRepository.save(payment);

            saveTransactionLog(payment.getBooking(), payment.getAmount(), "VNPAY",
                    TransactionStatus.SUCCESS, transactionNumber, parameters.toString());

        } catch (SeatUnavailableAfterPaymentException ex) {
            markPaymentRefundRequired(payment, transactionNumber, ex.getMessage(), parameters);
        }

        return ipnResponse("00", "Confirm Success");
    }

    private boolean canAttemptBookingConfirmation(Payment payment) {
        List<Booking> bookings;
        String groupCode = payment.getBookingGroupCode();

        if (groupCode != null && !groupCode.isBlank()) {
            bookings = bookingRepository.findByBookingGroupCodeOrderByCreatedAtAsc(groupCode);
        } else {
            bookings = List.of(payment.getBooking());
        }

        if (bookings.isEmpty()) {
            return false;
        }

        return bookings.stream().allMatch(booking ->
                booking.getStatus() == BookingStatus.PENDING
                        || booking.getStatus() == BookingStatus.EXPIRED
                        || booking.getStatus() == BookingStatus.CONFIRMED
        );
    }

    private void markPaymentRefundRequired(
            Payment payment,
            String transactionNumber,
            String reason,
            Map<String, String> parameters
    ) {
        payment.setGatewayTransactionId(transactionNumber);
        payment.setPaidAt(Instant.now());
        payment.setStatus(PaymentStatus.REFUND_REQUIRED);
        paymentRepository.save(payment);

        bookingService.cancelBookingsForPaymentRefund(payment.getBooking().getId());

        saveTransactionLog(payment.getBooking(), payment.getAmount(), "VNPAY",
                TransactionStatus.REFUND, transactionNumber,
                "REFUND_REQUIRED: " + reason + " | Raw: " + parameters);
    }

    private void saveTransactionLog(Booking booking, BigDecimal amount, String method,
                                    TransactionStatus status, String gatewayTxnId, String rawLog) {
        Transaction txn = new Transaction();
        txn.setBooking(booking);
        txn.setAmount(amount);
        txn.setPaymentMethod(method);
        txn.setStatus(status);
        txn.setGatewayTxnId(gatewayTxnId);
        txn.setRawLog(rawLog);
        transactionRepository.save(txn);
    }

    public static Map<String, String> ipnResponse(String responseCode, String message) {
        Map<String, String> response = new LinkedHashMap<>();
        response.put("Message", message);
        response.put("RspCode", responseCode);
        return response;
    }

    private String generatePaymentCode() {
        return "PAY" + UUID.randomUUID()
                .toString()
                .replace("-", "")
                .substring(0, 16)
                .toUpperCase();
    }

    @Transactional(readOnly = true)
    public PaymentResponse getVnPayPaymentStatus(String paymentCode) {
        Payment payment = paymentRepository.findByPaymentCode(paymentCode)
                .orElseThrow(() -> ApiException.notFound("Không tìm thấy giao dịch"));
        return new PaymentResponse(payment);
    }
}