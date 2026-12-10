package com.krasimirkolchev.ratesservice.unitTests;

import com.krasimirkolchev.ratesservice.cache.RatesCache;
import com.krasimirkolchev.ratesservice.dto.CurrencyRate;
import com.krasimirkolchev.ratesservice.enums.RateType;
import com.krasimirkolchev.ratesservice.exception.RatesProviderUnavailableException;
import com.krasimirkolchev.ratesservice.persistence.FiatRatesPersistence;
import com.krasimirkolchev.ratesservice.providers.MCCRatesProvider;
import com.krasimirkolchev.ratesservice.schedulers.FiatRatesUpdateCoordinator;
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
import java.util.concurrent.atomic.AtomicInteger;

import static com.krasimirkolchev.ratesservice.RatesTestsCommon.createRate;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class FiatRatesUpdateCoordinatorTest {
    private static final Duration CACHE_TTL = Duration.ofSeconds(180);
    private static final Executor DIRECT = Runnable::run;
    @Mock
    private RatesCache ratesCache;
    @Mock
    private MCCRatesProvider mcc;
    @Mock
    private FiatRatesPersistence ratesPersistence;

    private final List<CurrencyRate> rates = List.of(
            createRate("mcc", "USD", "EUR", "1.17"),
            createRate("mcc", "USD", "CZK", "20.84"),
            createRate("mcc", "USD", "GBP", "0.86"));

    @BeforeEach
    void setUp() {
        lenient().when(mcc.getProvider()).thenReturn("mcc");
    }

    @Test
    void update_shouldPersistThenCacheTheSnapshot() {
        when(mcc.fetchRates()).thenReturn(rates);

        coordinator(DIRECT).update().join();

        InOrder inOrder = inOrder(ratesPersistence, ratesCache);
        inOrder.verify(ratesPersistence).replaceAll("mcc", rates);
        inOrder.verify(ratesCache).replaceAll("mcc", rates, CACHE_TTL, RateType.FIAT);
        verify(ratesCache, never()).put(any(), any(), any());
    }

    @Test
    void update_shouldNotPersistOrCache_whenTheProviderFails() {
        when(mcc.fetchRates()).thenThrow(new RatesProviderUnavailableException("Provider unavailable"));

        coordinator(DIRECT).update().join();

        verifyNoInteractions(ratesPersistence, ratesCache);
    }

    @Test
    void update_shouldNotCache_whenPersistenceFails() {
        when(mcc.fetchRates()).thenReturn(rates);
        doThrow(new RuntimeException("Database unavailable")).when(ratesPersistence).replaceAll("mcc", rates);

        coordinator(DIRECT).update().join();

        verify(ratesPersistence).replaceAll("mcc", rates);
        verifyNoInteractions(ratesCache);
    }

    @ParameterizedTest
    @NullAndEmptySource
    void update_shouldKeepPreviousData_whenTheProviderReturnsNoRates(List<CurrencyRate> noRates) {
        when(mcc.fetchRates()).thenReturn(noRates);

        coordinator(DIRECT).update().join();

        verifyNoInteractions(ratesPersistence, ratesCache);
    }

    @Test
    void update_shouldRunAgain_afterAFailedRun() {
        AtomicInteger calls = new AtomicInteger();

        when(mcc.fetchRates()).thenAnswer(invocation -> {
            if (calls.incrementAndGet() == 1) {
                throw new RatesProviderUnavailableException("first run fails");
            }
            return rates;
        });

        FiatRatesUpdateCoordinator coordinator = coordinator(DIRECT);

        coordinator.update().join();
        verifyNoInteractions(ratesPersistence, ratesCache);

        coordinator.update().join();
        verify(ratesPersistence).replaceAll("mcc", rates);
        verify(ratesCache).replaceAll("mcc", rates, CACHE_TTL, RateType.FIAT);
    }

    @Test
    void update_shouldSkipASecondRun_whileTheFirstIsStillRunning() {
        Queue<Runnable> queue = new ArrayDeque<>();
        FiatRatesUpdateCoordinator coordinator = coordinator(queue::add);
        when(mcc.fetchRates()).thenReturn(rates);

        CompletableFuture<Void> first = coordinator.update();
        CompletableFuture<Void> second = coordinator.update();

        assertThat(first).isNotDone();
        assertThat(second).isDone();

        Runnable task;
        while ((task = queue.poll()) != null) {
            task.run();
        }
        first.join();

        verify(mcc, times(1)).fetchRates();
        verify(ratesPersistence, times(1)).replaceAll("mcc", rates);
    }

    private FiatRatesUpdateCoordinator coordinator(Executor executor) {
        return new FiatRatesUpdateCoordinator(CACHE_TTL, ratesCache, List.of(mcc), ratesPersistence, executor);
    }
}