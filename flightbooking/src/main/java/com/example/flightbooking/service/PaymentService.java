package com.example.flightbooking.service;

import com.example.flightbooking.dto.CreatePaymentRequest;
import com.example.flightbooking.dto.PaymentResponse;
import com.example.flightbooking.entity.*;
import com.example.flightbooking.exception.ApiException;
import com.example.flightbooking.repository.BookingRepository;
import com.example.flightbooking.repository.PaymentRepository;
import com.example.flightbooking.repository.TransactionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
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

    public PaymentService(PaymentRepository paymentRepository,
                          BookingRepository bookingRepository,
                          TransactionRepository transactionRepository,
                          BookingService bookingService,
                          VnPayService vnPayService) {
        this.paymentRepository = paymentRepository;
        this.bookingRepository = bookingRepository;
        this.transactionRepository = transactionRepository;
        this.bookingService = bookingService;
        this.vnPayService = vnPayService;
    }

    @Transactional
    public PaymentResponse createVnPayPayment(String userId,
                                              CreatePaymentRequest request,
                                              String clientIp) {
        UUID bookingId;
        try {
            bookingId = UUID.fromString(request.getBookingId());
        } catch (RuntimeException ex) {
            throw ApiException.badRequest("bookingId không hợp lệ");
        }

        Booking booking = bookingRepository.findByIdForUpdate(bookingId)
                .orElseThrow(() -> ApiException.notFound("Không tìm thấy booking"));

        if (!booking.getUser().getId().toString().equals(userId)) {
            throw ApiException.unauthorized("Bạn không có quyền thanh toán booking này");
        }
        if (booking.getStatus() != BookingStatus.PENDING) {
            throw ApiException.badRequest("Booking không còn ở trạng thái chờ thanh toán");
        }

        Instant now = Instant.now();
        Instant holdExpiresAt = booking.getSeats().stream()
                .map(seat -> seat.getFlightSeat().getHeldUntil())
                .filter(value -> value != null)
                .min(Instant::compareTo)
                .orElseThrow(() -> ApiException.badRequest("Booking không có ghế đang được giữ"));

        if (!holdExpiresAt.isAfter(now)) {
            throw ApiException.badRequest("Đã hết thời gian giữ ghế, vui lòng chọn ghế lại");
        }

        // Luôn khóa Payment sau khi đã khóa Booking.
        Payment existingPayment = paymentRepository.findByBookingIdForUpdate(bookingId).orElse(null);

        if (existingPayment != null) {
            if (existingPayment.getStatus() == PaymentStatus.PAID) {
                return new PaymentResponse(existingPayment);
            }

            if (existingPayment.getStatus() == PaymentStatus.REFUND_REQUIRED
                    || existingPayment.getStatus() == PaymentStatus.REFUNDED) {
                throw ApiException.badRequest("Giao dịch đã được ghi nhận hoàn tiền hoặc đang chờ hoàn tiền");
            }

            if (existingPayment.getStatus() == PaymentStatus.PENDING) {
                if (existingPayment.getExpiresAt() == null
                        || !existingPayment.getExpiresAt().isAfter(now)) {
                    throw ApiException.badRequest("Giao dịch đã hết hạn");
                }
                String checkoutUrl = vnPayService.createPaymentUrl(existingPayment, clientIp);
                return new PaymentResponse(existingPayment, checkoutUrl);
            }

            // Chỉ tái sử dụng giao dịch FAILED/EXPIRED; không hồi sinh REFUND_REQUIRED.
            if (existingPayment.getStatus() == PaymentStatus.FAILED
                    || existingPayment.getStatus() == PaymentStatus.EXPIRED) {
                existingPayment.setPaymentCode(generatePaymentCode());
                existingPayment.setGatewayTransactionId(null);
                existingPayment.setPaidAt(null);
                existingPayment.setProvider("VNPAY");
                existingPayment.setAmount(booking.getTotalPrice());
                existingPayment.setExpiresAt(holdExpiresAt);
                existingPayment.setStatus(PaymentStatus.PENDING);
                paymentRepository.save(existingPayment);

                saveTransactionLog(booking, existingPayment.getAmount(), "VNPAY",
                        TransactionStatus.INIT, null,
                        "Khởi tạo lại thanh toán VNPay: " + existingPayment.getPaymentCode());

                String checkoutUrl = vnPayService.createPaymentUrl(existingPayment, clientIp);
                return new PaymentResponse(existingPayment, checkoutUrl);
            }

            throw ApiException.badRequest("Trạng thái giao dịch hiện tại không cho phép tạo thanh toán mới");
        }

        Payment payment = new Payment();
        payment.setBooking(booking);
        payment.setProvider("VNPAY");
        payment.setAmount(booking.getTotalPrice());
        payment.setPaymentCode(generatePaymentCode());
        payment.setExpiresAt(holdExpiresAt);
        paymentRepository.save(payment);

        saveTransactionLog(booking, payment.getAmount(), "VNPAY", TransactionStatus.INIT,
                null, "Khởi tạo thanh toán VNPay: " + payment.getPaymentCode());

        String checkoutUrl = vnPayService.createPaymentUrl(payment, clientIp);
        return new PaymentResponse(payment, checkoutUrl);
    }

    private PaymentResponse createGroupPayment(String userId, String groupCode, String clientIp) {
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
            String checkoutUrl = vnPayService.createPaymentUrl(existing, clientIp);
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
        payment.setProvider("VNPAY");
        payment.setAmount(totalGroupAmount);
        payment.setPaymentCode(generatePaymentCode());
        payment.setExpiresAt(earliestExpiry);
        paymentRepository.save(payment);

        saveTransactionLog(primary, totalGroupAmount, "VNPAY", TransactionStatus.INIT, null,
                "Khởi tạo thanh toán vé khứ hồi nhóm: " + groupCode);

        String checkoutUrl = vnPayService.createPaymentUrl(payment, clientIp);
        return new PaymentResponse(payment, checkoutUrl);
    }

    /**
     * Sandbox: đọc không khóa để lấy bookingId, sau đó khóa Booking rồi Payment.
     */
    @Transactional
    public PaymentResponse completeSandboxPayment(String userId, String paymentCode) {
        Payment snapshot = paymentRepository.findByPaymentCode(paymentCode)
                .orElseThrow(() -> ApiException.notFound("Không tìm thấy giao dịch thanh toán"));
        UUID bookingId = snapshot.getBooking().getId();

        Booking booking = bookingRepository.findByIdForUpdate(bookingId)
                .orElseThrow(() -> ApiException.notFound("Không tìm thấy booking"));
        Payment payment = paymentRepository.findByPaymentCodeForUpdate(paymentCode)
                .orElseThrow(() -> ApiException.notFound("Không tìm thấy giao dịch thanh toán"));

        ensurePaymentBelongsToBooking(payment, booking);

        if (!booking.getUser().getId().toString().equals(userId)) {
            throw ApiException.unauthorized("Bạn không có quyền thanh toán giao dịch này");
        }

        if (payment.getStatus() == PaymentStatus.PAID) {
            return new PaymentResponse(payment);
        }
        if (payment.getStatus() != PaymentStatus.PENDING) {
            throw ApiException.badRequest("Giao dịch không thể thanh toán");
        }
        if (payment.getExpiresAt() == null || !payment.getExpiresAt().isAfter(Instant.now())) {
            throw ApiException.badRequest("Giao dịch đã hết hạn");
        }

        String sandboxTxnId = "SANDBOX-" + UUID.randomUUID();
        completeSuccessfulPayment(payment, booking, "SANDBOX", sandboxTxnId,
                "Thanh toán giả lập thành công");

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

        // Đây chỉ là snapshot để xác định bookingId, tuyệt đối không cập nhật snapshot này.
        Payment snapshot = paymentRepository.findByPaymentCode(paymentCode).orElse(null);
        if (snapshot == null) {
            return ipnResponse("01", "Order Not Found");
        }
        UUID bookingId = snapshot.getBooking().getId();

        Booking booking = bookingRepository.findByIdForUpdate(bookingId).orElse(null);
        if (booking == null) {
            return ipnResponse("01", "Order Not Found");
        }

        Payment payment = paymentRepository.findByPaymentCodeForUpdate(paymentCode).orElse(null);
        if (payment == null) {
            return ipnResponse("01", "Order Not Found");
        }
        if (!payment.getBooking().getId().equals(booking.getId())) {
            log.error("Payment {} không còn thuộc Booking {} sau khi khóa", paymentCode, bookingId);
            return ipnResponse("01", "Order Not Found");
        }
        if (!"VNPAY".equalsIgnoreCase(payment.getProvider())) {
            return ipnResponse("04", "Invalid payment provider");
        }

        String expectedAmount = payment.getAmount()
                .movePointRight(2)
                .toBigIntegerExact()
                .toString();
        if (!expectedAmount.equals(amount)) {
            return ipnResponse("04", "Invalid amount");
        }

        // IPN lặp: phản hồi thành công để VNPay không gửi lại; không ghi log/cập nhật lần hai.
        if (payment.getStatus() == PaymentStatus.PAID
                || payment.getStatus() == PaymentStatus.REFUND_REQUIRED
                || payment.getStatus() == PaymentStatus.REFUNDED) {
            return ipnResponse("00", "Confirm Success");
        }
        if (payment.getStatus() != PaymentStatus.PENDING) {
            return ipnResponse("02", "Order already handled");
        }

        boolean paymentSucceeded = "00".equals(responseCode) && "00".equals(transactionStatus);
        if (!paymentSucceeded) {
            if (transactionNumber != null && !transactionNumber.isBlank()) {
                payment.setGatewayTransactionId(transactionNumber);
            }
            payment.setStatus(PaymentStatus.FAILED);
            paymentRepository.save(payment);
            saveTransactionLog(booking, payment.getAmount(), "VNPAY",
                    TransactionStatus.FAILED, transactionNumber, parameters.toString());
            return ipnResponse("00", "Confirm Success");
        }

        if (transactionNumber == null || transactionNumber.isBlank()) {
            return ipnResponse("99", "Missing payment data");
        }

        completeSuccessfulPayment(payment, booking, "VNPAY", transactionNumber,
                "VNPay thanh toán thành công | Raw: " + parameters);
        return ipnResponse("00", "Confirm Success");
    }

    /**
     * Chuyển trạng thái Payment theo kết quả xác nhận Booking.
     * REFUND_REQUIRED biểu thị nghĩa vụ hoàn tiền, không có nghĩa tiền đã hoàn.
     */
    private void completeSuccessfulPayment(Payment payment,
                                           Booking booking,
                                           String provider,
                                           String gatewayTransactionId,
                                           String rawLog) {
        payment.setGatewayTransactionId(gatewayTransactionId);
        payment.setPaidAt(Instant.now());

        BookingConfirmationResult confirmationResult = bookingService.confirmBooking(booking.getId());
        switch (confirmationResult) {
            case CONFIRMED, ALREADY_CONFIRMED -> {
                payment.setStatus(PaymentStatus.PAID);
                paymentRepository.save(payment);
                saveTransactionLog(booking, payment.getAmount(), provider,
                        TransactionStatus.SUCCESS, gatewayTransactionId, rawLog);
            }
            case BOOKING_EXPIRED, SEAT_UNAVAILABLE, NOT_CONFIRMABLE -> {
                payment.setStatus(PaymentStatus.REFUND_REQUIRED);
                paymentRepository.save(payment);
                saveTransactionLog(booking, payment.getAmount(), provider,
                        TransactionStatus.REFUND, gatewayTransactionId,
                        "REFUND_REQUIRED - Booking confirmation result: " + confirmationResult
                                + " | " + rawLog);
                log.error("CẦN HOÀN TIỀN: Payment {}, Booking {}, kết quả xác nhận {}",
                        payment.getPaymentCode(), booking.getId(), confirmationResult);
            }
        }
    }

    private void ensurePaymentBelongsToBooking(Payment payment, Booking booking) {
        if (!payment.getBooking().getId().equals(booking.getId())) {
            throw ApiException.badRequest("Giao dịch thanh toán không thuộc booking tương ứng");
        }
    }

    private void saveTransactionLog(Booking booking,
                                    java.math.BigDecimal amount,
                                    String method,
                                    TransactionStatus status,
                                    String gatewayTxnId,
                                    String rawLog) {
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