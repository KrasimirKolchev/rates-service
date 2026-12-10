package com.krasimirkolchev.ratesservice.unitTests;

import com.krasimirkolchev.ratesservice.cache.RatesCache;
import com.krasimirkolchev.ratesservice.dto.CurrencyRate;
import com.krasimirkolchev.ratesservice.enums.RateType;
import com.krasimirkolchev.ratesservice.exception.RatesProviderUnavailableException;
import com.krasimirkolchev.ratesservice.persistence.CryptoRatesPersistence;
import com.krasimirkolchev.ratesservice.providers.CMCRatesProvider;
import com.krasimirkolchev.ratesservice.providers.OKXRatesProvider;
import com.krasimirkolchev.ratesservice.schedulers.CryptoRatesUpdateCoordinator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;

import static com.krasimirkolchev.ratesservice.RatesTestsCommon.createRate;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CryptoRatesUpdateCoordinatorTest {
    private static final Duration CACHE_TTL = Duration.ofSeconds(150);
    private static final Executor EXECUTOR = Runnable::run;
    @Mock
    private RatesCache ratesCache;
    @Mock
    private CMCRatesProvider cmc;
    @Mock
    private OKXRatesProvider okx;
    @Mock
    private CryptoRatesPersistence ratesPersistence;

    private final List<CurrencyRate> cmcRates = List.of(
            createRate("cmc", "USD", "BTC", "0.000016"),
            createRate("cmc", "USD", "USDT", "1.00"),
            createRate("cmc", "USD", "LTC", "0.022"));
    private final List<CurrencyRate> okxRates = List.of(
            createRate("okx", "USD", "BTC", "0.000017"));

    @BeforeEach
    void setUp() {
        lenient().when(cmc.getProvider()).thenReturn("cmc");
        lenient().when(okx.getProvider()).thenReturn("okx");
    }

    @Test
    void update_shouldPersistThenCacheTheSnapshot() {
        when(cmc.fetchRates()).thenReturn(cmcRates);

        cmcOnly(EXECUTOR).update().join();

        InOrder inOrder = inOrder(ratesPersistence, ratesCache);
        inOrder.verify(ratesPersistence).replaceAll("cmc", cmcRates);
        inOrder.verify(ratesCache).replaceAll("cmc", cmcRates, CACHE_TTL, RateType.CRYPTO);
        verify(ratesCache, never()).put(any(), any(), any());
    }

    @Test
    void update_shouldNotPersistOrCache_whenTheProviderFails() {
        when(cmc.fetchRates())
                .thenThrow(new RatesProviderUnavailableException("Provider unavailable"));

        cmcOnly(EXECUTOR).update().join();

        verifyNoInteractions(ratesPersistence, ratesCache);
    }

    @Test
    void update_shouldNotCache_whenPersistenceFails() {
        when(cmc.fetchRates()).thenReturn(cmcRates);
        doThrow(new RuntimeException("Database unavailable"))
                .when(ratesPersistence).replaceAll("cmc", cmcRates);

        cmcOnly(EXECUTOR).update().join();

        verify(ratesPersistence).replaceAll("cmc", cmcRates);
        verifyNoInteractions(ratesCache);
    }

    @ParameterizedTest
    @NullAndEmptySource
    void update_shouldKeepPreviousData_whenTheProviderReturnsNoRates(List<CurrencyRate> rates) {
        when(cmc.fetchRates()).thenReturn(rates);

        cmcOnly(EXECUTOR).update().join();

        verifyNoInteractions(ratesPersistence, ratesCache);
    }

    @Test
    void update_shouldStoreEachProviderUnderItsOwnName() {
        when(cmc.fetchRates()).thenReturn(cmcRates);
        when(okx.fetchRates()).thenReturn(okxRates);
        CryptoRatesUpdateCoordinator coordinator = new CryptoRatesUpdateCoordinator(
                CACHE_TTL,
                ratesCache,
                List.of(cmc, okx),
                ratesPersistence,
                EXECUTOR);

        coordinator.update().join();

        verify(ratesPersistence).replaceAll("cmc", cmcRates);
        verify(ratesPersistence).replaceAll("okx", okxRates);
        verify(ratesCache).replaceAll("cmc", cmcRates, CACHE_TTL, RateType.CRYPTO);
        verify(ratesCache).replaceAll("okx", okxRates, CACHE_TTL, RateType.CRYPTO);
    }

    @Test
    void update_shouldStillUpdateOkx_whenCmcFails() {
        when(cmc.fetchRates()).thenThrow(new RatesProviderUnavailableException("cmc down"));
        when(okx.fetchRates()).thenReturn(okxRates);
        CryptoRatesUpdateCoordinator coordinator = new CryptoRatesUpdateCoordinator(
                CACHE_TTL,
                ratesCache,
                List.of(cmc, okx),
                ratesPersistence,
                EXECUTOR);

        coordinator.update().join();

        verify(ratesPersistence).replaceAll("okx", okxRates);
        verify(ratesCache).replaceAll("okx", okxRates, CACHE_TTL, RateType.CRYPTO);
        verify(ratesPersistence, never()).replaceAll(eq("cmc"), any());
        verifyNoMoreInteractions(ratesPersistence, ratesCache);
    }

    @Test
    void update_shouldSkipASecondRun_whileTheFirstIsStillRunning() {
        Queue<Runnable> queue = new ArrayDeque<>();
        CryptoRatesUpdateCoordinator coordinator = cmcOnly(queue::add);
        when(cmc.fetchRates()).thenReturn(cmcRates);

        CompletableFuture<Void> first = coordinator.update();
        CompletableFuture<Void> second = coordinator.update();

        assertThat(first).isNotDone();
        assertThat(second).isDone();

        runAll(queue);
        first.join();
        verify(cmc, times(1)).fetchRates();

        coordinator.update();
        runAll(queue);
        verify(cmc, times(2)).fetchRates();
    }

    @Test
    void update_shouldReleaseTheRunningFlag_whenTheExecutorRejectsTheTask() {
        AtomicBoolean reject = new AtomicBoolean(true);

        Executor executor = task -> {
            if (reject.get()) {
                throw new RejectedExecutionException("queue full");
            }
            task.run();
        };

        CryptoRatesUpdateCoordinator coordinator = cmcOnly(executor);
        when(cmc.fetchRates()).thenReturn(cmcRates);

        coordinator.update().join();
        verifyNoInteractions(ratesPersistence, ratesCache);

        reject.set(false);
        coordinator.update().join();
        verify(ratesPersistence).replaceAll("cmc", cmcRates);
    }

    private static void runAll(Queue<Runnable> queue) {
        Runnable task;
        while ((task = queue.poll()) != null) {
            task.run();
        }
    }

    private CryptoRatesUpdateCoordinator cmcOnly(Executor executor) {
        return new CryptoRatesUpdateCoordinator(CACHE_TTL, ratesCache, List.of(cmc), ratesPersistence, executor);
    }
}