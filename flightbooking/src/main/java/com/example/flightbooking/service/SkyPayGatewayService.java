package com.example.flightbooking.service;

import com.example.flightbooking.entity.Payment;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeMap;

@Service
public class SkyPayGatewayService {

    private static final DateTimeFormatter DATE_FORMAT =
            DateTimeFormatter.ofPattern("yyyyMMddHHmmss")
                    .withZone(ZoneId.of("Asia/Ho_Chi_Minh"));

    @Value("${app.skypay.secret-key:SKYPAY_SECRET_KEY_2026}")
    private String secretKey;

    @Value("${app.skypay.merchant-id:SKYBOOKING01}")
    private String merchantId;

    @Value("${app.skypay.bank-bin:MB}")
    private String bankBin;

    @Value("${app.skypay.account-no:0987654321}")
    private String accountNo;

    @Value("${app.skypay.account-name:SKYBOOKING}")
    private String accountName;

    public String getMerchantId() {
        return merchantId;
    }

    public String createCheckoutUrl(Payment payment) {
        Map<String, String> params = new TreeMap<>();
        params.put("merchantId", merchantId);
        params.put("txnRef", payment.getPaymentCode());
        params.put("amount", payment.getAmount().toBigInteger().toString());
        params.put("orderInfo", "Thanh toan ve may bay " + payment.getPaymentCode());
        params.put("createDate", DATE_FORMAT.format(payment.getCreatedAt()));
        params.put("expireDate", DATE_FORMAT.format(payment.getExpiresAt()));
        params.put("bankBin", bankBin);
        params.put("accountNo", accountNo);
        params.put("accountName", accountName);

        String rawData = buildQuery(params);
        String signature = signHmacSha256(rawData);

        return "/skypay-checkout.html?" + rawData + "&signature=" + signature;
    }

    public String signCallbackData(String txnRef, String amount, String bankCode, String status) {
        Map<String, String> params = new TreeMap<>();
        params.put("amount", amount);
        params.put("bankCode", bankCode);
        params.put("status", status);
        params.put("txnRef", txnRef);
        return signHmacSha256(buildQuery(params));
    }

    public boolean verifySignature(Map<String, String> params, String receivedSignature) {
        if (receivedSignature == null || receivedSignature.isBlank()) {
            return false;
        }
        Map<String, String> signParams = new TreeMap<>();
        params.forEach((k, v) -> {
            if (!k.equals("signature") && v != null && !v.isBlank()) {
                signParams.put(k, v);
            }
        });
        String expected = signHmacSha256(buildQuery(signParams));
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                receivedSignature.getBytes(StandardCharsets.UTF_8)
        );
    }

    private String buildQuery(Map<String, String> params) {
        return params.entrySet().stream()
                .map(e -> URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8) + "="
                        + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
                .reduce((a, b) -> a + "&" + b)
                .orElse("");
    }

    private String signHmacSha256(String data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secretKey.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("Không thể tạo chữ ký giao dịch SkyPay", e);
        }
    }
}