
package com.example.flightbooking.config;

import java.time.Duration;

import org.springframework.boot.cache.autoconfigure.RedisCacheManagerBuilderCustomizer;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.serializer.RedisSerializationContext.SerializationPair;
import org.springframework.data.redis.serializer.RedisSerializer;

@Configuration(proxyBeanMethods = false)
@EnableCaching
public class CacheConfig {

    @Bean
    public RedisCacheManagerBuilderCustomizer redisCacheManagerBuilderCustomizer() {

        RedisCacheConfiguration baseConfig =
                RedisCacheConfiguration.defaultCacheConfig()
                        // JSON serialization for DTOs and collections
                        .serializeValuesWith(
                                SerializationPair.fromSerializer(
                                        RedisSerializer.json()
                                )
                        )

                        // Separate cache namespace from Redis seat locks
                        .computePrefixWith(
                                cacheName -> "skybooking:cache:"
                                        + cacheName + "::"
                        )

                        // Do not cache null values
                        .disableCachingNullValues();

        return builder -> builder

                // Default TTL for caches
                .cacheDefaults(
                        baseConfig.entryTtl(Duration.ofSeconds(45))
                )

                // Airport catalog: relatively stable data
                .withCacheConfiguration(
                        "airport-list",
                        baseConfig.entryTtl(Duration.ofHours(24))
                )

                // Flight search results
                .withCacheConfiguration(
                        "flight-search",
                        baseConfig.entryTtl(Duration.ofSeconds(45))
                )

                // Seven-day calendar prices
                .withCacheConfiguration(
                        "calendar-prices",
                        baseConfig.entryTtl(Duration.ofSeconds(45))
                );
    }
}
