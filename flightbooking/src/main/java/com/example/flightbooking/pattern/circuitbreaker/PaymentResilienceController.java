package com.example.flightbooking.pattern.circuitbreaker;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/payments/resilience")
public class PaymentResilienceController {

    private final PaymentGatewayCircuitBreaker circuitBreaker;
    private final ExternalPaymentGatewayClient gatewayClient;

    public PaymentResilienceController(PaymentGatewayCircuitBreaker circuitBreaker,
                                       ExternalPaymentGatewayClient gatewayClient) {
        this.circuitBreaker = circuitBreaker;
        this.gatewayClient = gatewayClient;
    }

    @PostMapping("/charge")
    public ResponseEntity< Map< String, Object > > processPayment(
            @RequestParam String pnr,
            @RequestParam(defaultValue = "1500000") long amount,
            @RequestParam(defaultValue = "false") boolean simulateOutage) {

        long startNs = System.nanoTime();

        return circuitBreaker.execute(
                () -> {
                    String txnId = gatewayClient.chargeVnpayGateway(pnr, amount, simulateOutage);
                    long latencyMs = (System.nanoTime() - startNs) / 1_000_000;
                    return ResponseEntity.ok()
                            .header("X-Circuit-State", circuitBreaker.getCurrentState().name())
                            .body(Map.of(
                                    "status", "SUCCESS",
                                    "pnr", pnr,
                                    "transactionId", txnId,
                                    "circuitState", circuitBreaker.getCurrentState().name(),
                                    "latencyMs", latencyMs
                            ));
                },
                ex -> {
                    long latencyMs = (System.nanoTime() - startNs) / 1_000_000;
                    CircuitState currentState = circuitBreaker.getCurrentState();
                    return ResponseEntity.status(HttpStatus.ACCEPTED)
                            .header("X-Circuit-State", currentState.name())
                            .body(Map.of(
                                    "status", "QUEUED_FOR_RETRY_FALLBACK",
                                    "pnr", pnr,
                                    "reason", ex.getMessage(),
                                    "circuitState", currentState.name(),
                                    "latencyMs", latencyMs
                            ));
                }
        );
    }

    @GetMapping("/status")
    public Map<String, Object> getCircuitStatus() {
        return circuitBreaker.getMetrics();
    }
}