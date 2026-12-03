
package com.example.flightbooking.service;

import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
public class CacheInvalidationService {

    private final CacheManager cacheManager;

    public CacheInvalidationService(CacheManager cacheManager) {
        this.cacheManager = cacheManager;
    }

    public void evictAirportListAfterCommit() {
        evictAfterCommit("airport-list");
    }

    public void evictFlightReadCachesAfterCommit() {
        evictAfterCommit("flight-search", "calendar-prices");
    }

    private void evictAfterCommit(String... cacheNames) {

        Runnable eviction = () -> {
            for (String cacheName : cacheNames) {
                Cache cache = cacheManager.getCache(cacheName);

                if (cache != null) {
                    cache.clear();
                }
            }
        };

        if (TransactionSynchronizationManager.isActualTransactionActive()
                && TransactionSynchronizationManager.isSynchronizationActive()) {

            TransactionSynchronizationManager.registerSynchronization(
                    new TransactionSynchronization() {
                        @Override
                        public void afterCommit() {
                            eviction.run();
                        }
                    }
            );

        } else {
            eviction.run();
        }
    }
}
