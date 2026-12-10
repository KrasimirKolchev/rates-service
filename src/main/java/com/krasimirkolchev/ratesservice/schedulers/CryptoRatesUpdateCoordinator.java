package com.krasimirkolchev.ratesservice.schedulers;

import com.krasimirkolchev.ratesservice.cache.RatesCache;
import com.krasimirkolchev.ratesservice.dto.CurrencyRate;
import com.krasimirkolchev.ratesservice.enums.RateType;
import com.krasimirkolchev.ratesservice.persistence.CryptoRatesPersistence;
import com.krasimirkolchev.ratesservice.persistence.RatesPersistence;
import com.krasimirkolchev.ratesservice.providers.CryptoRatesProvider;
import com.krasimirkolchev.ratesservice.providers.RatesProvider;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;

@Slf4j
@Service
public class CryptoRatesUpdateCoordinator {
    private final Duration cacheTtl;
    private final RatesCache ratesCache;
    private final List<CryptoRatesProvider> ratesProviders;
    private final RatesPersistence ratesPersistence;
    private final Executor cryptoRatesExecutor;
    private final AtomicBoolean updateRunning = new AtomicBoolean(false);

    @Autowired
    public CryptoRatesUpdateCoordinator(
            @Value("${crypto.cache.ttl}") Duration cacheTtl,
            RatesCache ratesCache,
            List<CryptoRatesProvider> ratesProviders,
            CryptoRatesPersistence ratesPersistence,
            @Qualifier("cryptoRatesExecutor") Executor cryptoRatesExecutor) {
        if (cacheTtl.isZero() || cacheTtl.isNegative()) {
            throw new IllegalArgumentException("crypto.cache.ttl must be positive");
        }
        this.cacheTtl = cacheTtl;
        this.ratesCache = ratesCache;
        this.ratesProviders = ratesProviders;
        this.ratesPersistence = ratesPersistence;
        this.cryptoRatesExecutor = cryptoRatesExecutor;
    }

    public CompletableFuture<Void> update() {
        if (!updateRunning.compareAndSet(false, true)) {
            log.debug("Crypto rates update already running");
            return CompletableFuture.completedFuture(null);
        }

        try {
            CompletableFuture<?>[] futures = ratesProviders.stream()
                    .map(this::updateProviderAsync)
                    .toArray(CompletableFuture[]::new);

            return CompletableFuture.allOf(futures)
                    .whenComplete((result, error) -> updateRunning.set(false));
        } catch (RuntimeException e) {
            updateRunning.set(false);
            throw e;
        }
    }

    private CompletableFuture<Void> updateProviderAsync(RatesProvider provider) {
        try {
            return CompletableFuture
                    .supplyAsync(provider::fetchRates, cryptoRatesExecutor)
                    .thenAccept(rates -> updateProvider(provider, rates))
                    .exceptionally(error -> {
                        log.error("Failed to update crypto provider {}", provider.getProvider(), error);
                        return null;
                    });
        } catch (RejectedExecutionException e) {
            log.error("Update rejected for {}", provider.getProvider(), e);
            return CompletableFuture.completedFuture(null);
        }
    }

    private void updateProvider(RatesProvider provider, List<CurrencyRate> rates) {
        String providerName = provider.getProvider();

        if (rates == null || rates.isEmpty()) {
            log.warn("No rates from {}, keeping previous data", providerName);
            return;
        }

        ratesPersistence.replaceAll(providerName, rates);
        ratesCache.replaceAll(providerName, rates, cacheTtl, RateType.CRYPTO);

        log.info("Crypto rates updated for {}", providerName);
    }
}
