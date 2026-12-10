package com.krasimirkolchev.ratesservice.integrationTests;

import com.krasimirkolchev.ratesservice.dto.CurrencyRate;
import com.krasimirkolchev.ratesservice.enums.CurrencyState;
import com.krasimirkolchev.ratesservice.enums.RateType;
import com.krasimirkolchev.ratesservice.persistence.FiatRatesModel;
import com.krasimirkolchev.ratesservice.schedulers.FiatRatesUpdateCoordinator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.krasimirkolchev.ratesservice.RatesTestsCommon.createRate;
import static org.assertj.core.api.Assertions.assertThat;

class FiatUpdateIntegrationTest extends BaseIntegrationTest {
    private static final String MCC_ENDPOINT = "/api/latest.json";
    private static final String TS_1 = "2026-08-18T07:00:00Z";
    private static final String TS_2 = "2026-08-18T07:06:00Z";
    private static final Instant EXISTING_TS = Instant.parse("2026-08-18T06:00:00Z");

    @Autowired
    private FiatRatesUpdateCoordinator coordinator;

    @Test
    void update_shouldDeactivatePreviousRatesAndKeepHistory() {
        stubFiat(body(TS_1, Map.of("EUR", 1.17)));
        coordinator.update().join();

        stubFiat(body(TS_2, Map.of("EUR", 1.19)));
        coordinator.update().join();

        List<FiatRatesModel> rows = fiatRatesRepository.findAll();
        assertThat(rows).hasSize(2);
        assertThat(rows).filteredOn(r -> r.getCurrencyState() == CurrencyState.ACTIVE)
                .singleElement()
                .satisfies(r -> {
                    assertThat(r.getPrice()).isEqualByComparingTo("1.19");
                    assertThat(r.getUpdatedAt()).isEqualTo(Instant.parse(TS_2));
                });
        assertThat(rows).filteredOn(r -> r.getCurrencyState() == CurrencyState.INACTIVE)
                .singleElement()
                .satisfies(r -> assertThat(r.getPrice()).isEqualByComparingTo("1.17"));

        assertThat(ratesCache.get("mcc", "USD", "EUR").orElseThrow().getRate())
                .isEqualByComparingTo("1.19");
        List<CurrencyRate> snapshot = ratesCache.getAllRates().get(RateType.FIAT).get("mcc");
        assertThat(snapshot).hasSize(1);
        assertThat(snapshot.get(0).getRate()).isEqualByComparingTo("1.19");
    }

    @Test
    void update_shouldNotTouchCryptoRatesOrCryptoCache() {
        CurrencyRate btc = createRate("cmc", "USD", "BTC", "0.00002");
        saveCrypto("cmc", btc);
        cacheCrypto("cmc", btc);

        stubFiat(body(TS_1, Map.of("EUR", 1.17)));
        coordinator.update().join();

        assertThat(cryptoRatesRepository.findAll()).singleElement()
                .satisfies(r -> assertThat(r.getCurrencyState()).isEqualTo(CurrencyState.ACTIVE));
        assertThat(ratesCache.get("cmc", "USD", "BTC")).isPresent();
        assertThat(ratesCache.getAllRates().get(RateType.CRYPTO)).containsOnlyKeys("cmc");
    }

    @Test
    void update_shouldNotDeactivateRatesOfOtherProviders() {
        fiatRatesPersistence.replaceAll(
                "backup",
                List.of(createRate("backup", "USD", "EUR", "1.30")));

        stubFiat(body(TS_1, Map.of("EUR", 1.17)));
        coordinator.update().join();

        assertThat(fiatRatesRepository
                .findFirstByProviderAndBaseAndQuoteAndCurrencyStateOrderByUpdatedAtDesc(
                        "backup", "USD", "EUR", CurrencyState.ACTIVE))
                .get()
                .satisfies(r -> assertThat(r.getPrice()).isEqualByComparingTo("1.30"));
        assertStored("EUR", "1.17");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"base\":\"USD\",\"rates\":{\"JPY\":147.25},\"ts\":\"2026-08-18T07:00:00Z\"}", // none configured
            "{\"base\":\"USD\",\"rates\":{},\"ts\":\"2026-08-18T07:00:00Z\"}",               // empty
            "{\"base\":\"USD\",\"ts\":\"2026-08-18T07:00:00Z\"}"                              // missing (needs MCC null check)
    })
    void update_shouldKeepExistingRates_whenResponseHasNoUsableRates(String body) {
        seedExisting();
        stubFiat(body);

        coordinator.update().join();

        assertExisting();
    }

    @Test
    void update_shouldRecoverOnTheNextRun_afterAFailure() {
        wireMock.stubFor(get(urlPathEqualTo(MCC_ENDPOINT)).willReturn(serverError()));
        coordinator.update().join();

        stubFiat(body(TS_1, Map.of("EUR", 1.17)));
        coordinator.update().join();

        assertStored("EUR", "1.17");
    }

    @Test
    void update_shouldSkipASecondRun_whileTheFirstIsStillRunning() {
        wireMock.stubFor(get(urlPathEqualTo(MCC_ENDPOINT))
                .willReturn(okJson(body(TS_1, Map.of("EUR", 1.17))).withFixedDelay(300)));

        CompletableFuture<Void> first = coordinator.update();
        CompletableFuture<Void> second = coordinator.update();
        first.join();
        second.join();

        wireMock.verify(1, getRequestedFor(urlPathEqualTo(MCC_ENDPOINT)));
        assertThat(fiatRatesRepository.findAll()).hasSize(1);
    }

    private void seedExisting() {
        CurrencyRate existing = createRate("mcc", "USD", "EUR", "1.10", EXISTING_TS);
        saveFiat(existing);
        cacheFiat(existing);
    }

    private void assertExisting() {
        FiatRatesModel row = activeRow("EUR");
        assertThat(row.getPrice()).isEqualByComparingTo("1.10");
        assertThat(row.getUpdatedAt()).isEqualTo(EXISTING_TS);
        assertThat(fiatRatesRepository.findAll()).hasSize(1);

        assertThat(ratesCache.get("mcc", "USD", "EUR").orElseThrow().getRate())
                .isEqualByComparingTo("1.10");
        List<CurrencyRate> snapshot = ratesCache.getAllRates().get(RateType.FIAT).get("mcc");
        assertThat(snapshot).hasSize(1);
        assertThat(snapshot.get(0).getRate()).isEqualByComparingTo("1.10");
    }

    private void assertStored(String quote, String price) {
        assertThat(activeRow(quote).getPrice()).isEqualByComparingTo(price);
        assertThat(ratesCache.get("mcc", "USD", quote).orElseThrow().getRate())
                .isEqualByComparingTo(price);
    }

    private FiatRatesModel activeRow(String quote) {
        return fiatRatesRepository
                .findFirstByProviderAndBaseAndQuoteAndCurrencyStateOrderByUpdatedAtDesc(
                        "mcc", "USD", quote, CurrencyState.ACTIVE)
                .orElseThrow(() -> new AssertionError("No active mcc rate for USD/" + quote));
    }

    private void stubFiat(String json) {
        wireMock.stubFor(get(urlPathEqualTo(MCC_ENDPOINT)).willReturn(okJson(json)));
    }

    private static String body(String ts, Map<String, Double> rates) {
        String json = rates.entrySet().stream()
                .map(e -> "\"%s\":%s".formatted(e.getKey(), e.getValue()))
                .collect(Collectors.joining(","));
        return "{\"base\":\"USD\",\"rates\":{" + json + "},\"ts\":\"" + ts + "\"}";
    }
}