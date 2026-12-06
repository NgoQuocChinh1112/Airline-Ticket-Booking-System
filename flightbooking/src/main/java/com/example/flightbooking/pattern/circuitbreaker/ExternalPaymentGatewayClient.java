package com.example.flightbooking.pattern.circuitbreaker;

import org.springframework.stereotype.Service;

@Service
public class ExternalPaymentGatewayClient {

    /**
     * Gọi cổng thanh toán đối tác (VNPay).
     * Khi simulateOutage=true, mô phỏng sự cố mạng treo 1.5s và ném lỗi 503.
     */
    public String chargeVnpayGateway(String pnr, long amount, boolean simulateOutage) {
        if (simulateOutage) {
            try {
                Thread.sleep(1500); // Mô phỏng timeout mạng 1.5 giây
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            throw new RuntimeException("VNPay Gateway 503 Service Unavailable (Timeout)");
        }

        // Xử lý bình thường (~15ms)
        try {
            Thread.sleep(15);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return "VNPAY_TXN_" + pnr + "_" + System.currentTimeMillis();
    }
}