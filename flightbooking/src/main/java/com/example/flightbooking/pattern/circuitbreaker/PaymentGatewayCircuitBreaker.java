package com.example.flightbooking.pattern.circuitbreaker;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.function.Supplier;

@Component
public class PaymentGatewayCircuitBreaker {

    @Value("${app.circuit-breaker.enabled:true}")
    private boolean enabled;

    @Value("${app.circuit-breaker.failure-threshold:5}")
    private int failureThreshold;

    @Value("${app.circuit-breaker.open-duration-ms:15000}")
    private long openDurationMs;

    @Value("${app.circuit-breaker.half-open-max-calls:2}")
    private int halfOpenMaxCalls;

    private final AtomicReference<CircuitState> state = new AtomicReference<>(CircuitState.CLOSED);
    private final AtomicInteger consecutiveFailures = new AtomicInteger(0);
    private final AtomicInteger halfOpenTrials = new AtomicInteger(0);
    private final AtomicLong openedAtMs = new AtomicLong(0);
    private final AtomicLong fastRejectedCount = new AtomicLong(0);

    public <T> T execute(Supplier<T> primaryCall, Function<Throwable, T> fallback) {
        // Bỏ qua Circuit Breaker khi đo kịch bản TRƯỚC cải tiến (CIRCUIT_BREAKER_ENABLED=false)
        if (!enabled) {
            return primaryCall.get();
        }

        CircuitState current = evaluateStateBeforeCall();

        // 1. Mạch đang OPEN -> Ngắt mạch tức thì (Fail-Fast) và chạy Fallback
        if (current == CircuitState.OPEN) {
            fastRejectedCount.incrementAndGet();
            return fallback.apply(new IllegalStateException("Circuit Breaker đang OPEN - Ngắt kết nối VNPay tạm thời"));
        }

        // 2. Giới hạn số request thăm dò khi mạch đang HALF_OPEN
        if (current == CircuitState.HALF_OPEN && halfOpenTrials.incrementAndGet() > halfOpenMaxCalls) {
            fastRejectedCount.incrementAndGet();
            return fallback.apply(new IllegalStateException("Circuit Breaker đang HALF_OPEN - Đã đủ lượt thăm dò"));
        }

        // 3. Thực thi lời gọi dịch vụ ngoài
        try {
            T result = primaryCall.get();
            onSuccess();
            return result;
        } catch (Exception ex) {
            onFailure();
            return fallback.apply(ex);
        }
    }

    private synchronized CircuitState evaluateStateBeforeCall() {
        if (state.get() == CircuitState.OPEN) {
            long elapsed = System.currentTimeMillis() - openedAtMs.get();
            if (elapsed >= openDurationMs) {
                state.set(CircuitState.HALF_OPEN);
                halfOpenTrials.set(0);
            }
        }
        return state.get();
    }

    private synchronized void onSuccess() {
        consecutiveFailures.set(0);
        if (state.get() == CircuitState.HALF_OPEN) {
            state.set(CircuitState.CLOSED);
            halfOpenTrials.set(0);
        }
    }

    private synchronized void onFailure() {
        int failures = consecutiveFailures.incrementAndGet();
        if (state.get() == CircuitState.HALF_OPEN || failures >= failureThreshold) {
            state.set(CircuitState.OPEN);
            openedAtMs.set(System.currentTimeMillis());
            halfOpenTrials.set(0);
        }
    }

    public CircuitState getCurrentState() {
        return evaluateStateBeforeCall();
    }

    public Map<String, Object> getMetrics() {
        return Map.of(
                "enabled", enabled,
                "state", evaluateStateBeforeCall().name(),
                "consecutiveFailures", consecutiveFailures.get(),
                "failureThreshold", failureThreshold,
                "fastRejectedCount", fastRejectedCount.get()
        );
    }
}