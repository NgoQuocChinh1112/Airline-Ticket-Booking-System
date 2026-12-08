package com.example.flightbooking.controller;

import com.example.flightbooking.dto.CreatePaymentRequest;
import com.example.flightbooking.dto.PaymentResponse;
import com.example.flightbooking.exception.ApiException;
import com.example.flightbooking.service.PaymentService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@RestController
@RequestMapping("/payments")
public class PaymentController {

    private static final Logger log = LoggerFactory.getLogger(PaymentController.class);
    private static final Pattern PAYMENT_CODE_PATTERN = Pattern.compile("PAY[A-Z0-9]{16}");

    private final PaymentService paymentService;

    @Value("${app.skypay.webhook-api-key:SEPAY_SECRET_2026}")
    private String webhookApiKey;

    public PaymentController(PaymentService paymentService) {
        this.paymentService = paymentService;
    }

    @PostMapping
    public PaymentResponse createPayment(
            Authentication authentication,
            @Valid @RequestBody CreatePaymentRequest request,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            HttpServletRequest httpRequest
    ) {
        String userId = (String) authentication.getPrincipal();

        String clientIp = httpRequest.getHeader("X-Forwarded-For");
        if (clientIp == null || clientIp.isBlank()) {
            clientIp = httpRequest.getRemoteAddr();
        } else {
            clientIp = clientIp.split(",")[0].trim();
        }

        return paymentService.createVnPayPayment(
                userId, request, clientIp, idempotencyKey
        );
    }

    @PostMapping("/skypay/callback")
    public Map<String, String> handleSkyPayCallback(@RequestBody Map<String, String> payload) {
        return paymentService.processSkyPayCallback(payload);
    }

    @PostMapping("/skypay/webhook")
    public ResponseEntity <Map<String, Object>> handleBankWebhook(
            @RequestHeader(value = "Authorization", required = false) String authHeader,
            @RequestBody Map<String, Object> payload
    ) {
        Map<String, Object> res = new LinkedHashMap<>();

        String expectedHeader = "Apikey " + webhookApiKey;
        if (authHeader == null || !authHeader.equals(expectedHeader)) {
            log.warn("Từ chối Webhook ngân hàng do sai API Key");
            res.put("success", false);
            res.put("message", "Invalid API Key");
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(res);
        }

        String transferType = String.valueOf(payload.getOrDefault("transferType", ""));
        if (!"in".equalsIgnoreCase(transferType)) {
            res.put("success", true);
            res.put("message", "Ignored outgoing transaction");
            return ResponseEntity.ok(res);
        }

        String content = String.valueOf(payload.getOrDefault("content", "")).toUpperCase();
        Matcher matcher = PAYMENT_CODE_PATTERN.matcher(content);
        if (!matcher.find()) {
            res.put("success", true);
            res.put("message", "No payment code found in content");
            return ResponseEntity.ok(res);
        }
        String paymentCode = matcher.group();

        long receivedAmount;
        try {
            String rawAmount = String.valueOf(payload.getOrDefault("transferAmount", "0"))
                    .replaceAll("[^0-9]", "");
            receivedAmount = rawAmount.isEmpty() ? 0L : Long.parseLong(rawAmount);
        } catch (NumberFormatException ex) {
            log.warn("Không thể phân tích số tiền từ webhook: {}", payload.get("transferAmount"));
            res.put("success", false);
            res.put("message", "Invalid transferAmount");
            return ResponseEntity.badRequest().body(res);
        }

        String gateway = String.valueOf(payload.getOrDefault("gateway", "BANK"));
        String bankTxnId = String.valueOf(payload.getOrDefault("referenceCode", "BANK" + System.currentTimeMillis()));

        paymentService.confirmRealBankTransfer(
                paymentCode,
                receivedAmount,
                gateway,
                bankTxnId,
                payload.toString()
        );

        res.put("success", true);
        res.put("paymentCode", paymentCode);
        res.put("receivedAmount", receivedAmount);
        return ResponseEntity.ok(res);
    }

    @PostMapping("/{paymentCode}/sandbox/complete")
    public PaymentResponse completeSandboxPayment(
            Authentication authentication,
            @PathVariable String paymentCode
    ) {
        String userId = (String) authentication.getPrincipal();
        return paymentService.completeSandboxPayment(userId, paymentCode);
    }

    @GetMapping("/vnpay/ipn")
    public Map<String, String> handleVnPayIpn(@RequestParam Map<String, String> parameters) {
        try {
            return paymentService.processVnPayIpn(parameters);
        } catch (ApiException ex) {
            log.warn("IPN VNPay không xử lý được: {}", ex.getMessage());
            return PaymentService.ipnResponse("99", ex.getMessage());
        } catch (RuntimeException ex) {
            log.error("Lỗi không mong đợi khi xử lý IPN VNPay", ex);
            return PaymentService.ipnResponse("99", "Unknown error");
        }
    }

    @GetMapping("/vnpay/return")
    public PaymentResponse handleVnPayReturn(@RequestParam Map<String, String> parameters) {
        paymentService.processVnPayIpn(parameters);
        String paymentCode = parameters.get("vnp_TxnRef");
        if (paymentCode == null || paymentCode.isBlank()) {
            throw ApiException.badRequest("Thiếu mã giao dịch vnp_TxnRef");
        }
        return paymentService.getVnPayPaymentStatus(paymentCode);
    }

    @GetMapping("/vnpay/status/{paymentCode}")
    public PaymentResponse getVnPayPaymentStatus(@PathVariable String paymentCode) {
        return paymentService.getVnPayPaymentStatus(paymentCode);
    }
}