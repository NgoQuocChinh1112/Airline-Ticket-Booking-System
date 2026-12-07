package com.example.flightbooking.pattern.throttling;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Collections;
import java.util.List;

@Service
public class TokenBucketRateLimiter {

    private static final Logger log = LoggerFactory.getLogger(TokenBucketRateLimiter.class);

    private static final String TOKEN_BUCKET_LUA = """
            local key = KEYS[1]
            local capacity = tonumber(ARGV[1])
            local refill_rate = tonumber(ARGV[2])
            local now_ms = tonumber(ARGV[3])
            local ttl_sec = tonumber(ARGV[4])

            local bucket = redis.call('HMGET', key, 'tokens', 'last_refill')
            local tokens = tonumber(bucket[1])
            local last_refill = tonumber(bucket[2])

            if tokens == nil then
                tokens = capacity
                last_refill = now_ms
            else
                local elapsed_sec = math.max(0, (now_ms - last_refill) / 1000.0)
                tokens = math.min(capacity, tokens + elapsed_sec * refill_rate)
                last_refill = now_ms
            end

            local allowed = 0
            local retry_after = 0
            if tokens >= 1.0 then
                allowed = 1
                tokens = tokens - 1.0
            else
                retry_after = math.ceil((1.0 - tokens) / refill_rate)
            end

            redis.call('HSET', key, 'tokens', tostring(tokens), 'last_refill', tostring(last_refill))
            redis.call('EXPIRE', key, ttl_sec)

            return {allowed, math.floor(tokens), retry_after}
            """;

    private final StringRedisTemplate redisTemplate;
    private final DefaultRedisScript<List> tokenBucketScript;

    public TokenBucketRateLimiter(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
        this.tokenBucketScript = new DefaultRedisScript<>(TOKEN_BUCKET_LUA, List.class);
    }

    public RateLimitResult tryConsume(String clientKey, RateLimitRule rule) {
        String redisKey = "skybooking:ratelimit:" + rule.getBucketName() + ":" + clientKey;
        try {
            List<?> rawResult = redisTemplate.execute(
                    tokenBucketScript,
                    Collections.singletonList(redisKey),
                    String.valueOf(rule.getCapacity()),
                    String.valueOf(rule.getRefillTokensPerSecond()),
                    String.valueOf(Instant.now().toEpochMilli()),
                    String.valueOf(rule.getIdleTtlSeconds())
            );

            if (rawResult == null || rawResult.size() < 3) {
                return RateLimitResult.allowedResult(rule.getCapacity(), rule.getCapacity());
            }

            boolean allowed = ((Number) rawResult.get(0)).longValue() == 1L;
            long remaining = ((Number) rawResult.get(1)).longValue();
            long retryAfter = ((Number) rawResult.get(2)).longValue();

            return new RateLimitResult(allowed, rule.getCapacity(), remaining, retryAfter);
        } catch (Exception ex) {
            log.warn("Redis rate-limiter fallback (fail-open) cho key={}: {}", redisKey, ex.getMessage());
            return RateLimitResult.allowedResult(rule.getCapacity(), rule.getCapacity());
        }
    }

    public record RateLimitResult(boolean allowed, int limit, long remaining, long retryAfterSeconds) {
        public static RateLimitResult allowedResult(int limit, long remaining) {
            return new RateLimitResult(true, limit, remaining, 0);
        }
    }
}