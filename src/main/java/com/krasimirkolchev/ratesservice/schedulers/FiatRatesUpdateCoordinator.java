package com.krasimirkolchev.ratesservice.schedulers;

import com.krasimirkolchev.ratesservice.cache.RatesCache;
import com.krasimirkolchev.ratesservice.dto.CurrencyRate;
import com.krasimirkolchev.ratesservice.enums.RateType;
import com.krasimirkolchev.ratesservice.persistence.FiatRatesPersistence;
import com.krasimirkolchev.ratesservice.persistence.RatesPersistence;
import com.krasimirkolchev.ratesservice.providers.FiatRatesProvider;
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
public class FiatRatesUpdateCoordinator {
    private final Duration cacheTtl;
    private final RatesCache ratesCache;
    private final List<FiatRatesProvider> ratesProviders;
    private final RatesPersistence ratesPersistence;
    private final Executor fiatRatesExecutor;
    private final AtomicBoolean updateRunning = new AtomicBoolean(false);

    @Autowired
    public FiatRatesUpdateCoordinator(
            @Value("${fiat.cache.ttl}") Duration cacheTtl,
            RatesCache ratesCache,
            List<FiatRatesProvider> ratesProviders,
            FiatRatesPersistence ratesPersistence,
            @Qualifier("fiatRatesExecutor") Executor fiatRatesExecutor) {
        if (cacheTtl.isZero() || cacheTtl.isNegative()) {
            throw new IllegalArgumentException("fiat.cache.ttl must be positive");
        }
        this.cacheTtl = cacheTtl;
        this.ratesCache = ratesCache;
        this.ratesProviders = ratesProviders;
        this.ratesPersistence = ratesPersistence;
        this.fiatRatesExecutor = fiatRatesExecutor;
    }

    public CompletableFuture<Void> update() {
        if (!updateRunning.compareAndSet(false, true)) {
            log.debug("Fiat rates update already running");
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
                    .supplyAsync(provider::fetchRates, fiatRatesExecutor)
                    .thenAccept(rates -> updateProvider(provider, rates))
                    .exceptionally(error -> {
                        log.error("Failed to update fiat provider {}", provider.getProvider(), error);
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
        ratesCache.replaceAll(providerName, rates, cacheTtl, RateType.FIAT);

        log.info("Fiat rates updated for {}", providerName);
    }

}
