package com.krasimirkolchev.ratesservice.integrationTests;

import com.krasimirkolchev.ratesservice.dto.CurrencyRate;
import com.krasimirkolchev.ratesservice.enums.CurrencyState;
import com.krasimirkolchev.ratesservice.enums.RateType;
import com.krasimirkolchev.ratesservice.persistence.CryptoRatesModel;
import com.krasimirkolchev.ratesservice.schedulers.CryptoRatesUpdateCoordinator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.krasimirkolchev.ratesservice.RatesTestsCommon.createRate;
import static org.assertj.core.api.Assertions.assertThat;

class CryptoUpdateIntegrationTest extends BaseIntegrationTest {
    private static final String CMC_PATH = "/v2/cryptocurrency/quotes/latest";
    private static final String OKX_PATH = "/api/v5/market/index-tickers";
    private static final String BINANCE_PATH = "/api/v3/ticker/price";
    private static final Instant TS = Instant.parse("2026-08-18T08:00:00Z");

    @Autowired
    private CryptoRatesUpdateCoordinator coordinator;

    @Test
    void update_shouldStoreRatesOfAllProvidersSeparately() {
        stubCmc(Map.of("BTC", 50000.0), "bitcoin");
        stubOkx(Map.of("BTC", 40000.0));
        stubBinance(Map.of("BTCUSDC", 50000.0, "USDCUSD", 1.0));

        coordinator.update().join();

        assertStored("cmc", "BTC", "0.000020");
        assertStored("okx", "BTC", "0.000025");
        assertStored("binance", "BTC", "0.000020");
        assertThat(ratesCache.getAllRates().get(RateType.CRYPTO).keySet())
                .containsExactlyInAnyOrder("cmc", "okx", "binance");
    }

    @Test
    void update_shouldKeepCmcRates_whenOnlyOkxSucceeds() {
        seed("cmc", "BTC", "0.00002");
        stubCmcError();
        stubBinanceError();
        stubOkx(Map.of("BTC", 40000.0));

        coordinator.update().join();

        assertStored("cmc", "BTC", "0.00002");
        assertStored("okx", "BTC", "0.000025");
    }

    @Test
    void update_shouldKeepOkxRates_whenOnlyCmcSucceeds() {
        seed("okx", "BTC", "0.000025");
        stubOkxError();
        stubBinanceError();
        stubCmc(Map.of("BTC", 50000.0), "bitcoin");

        coordinator.update().join();

        List<CryptoRatesModel> all = cryptoRatesRepository.findAll();
        assertThat(all.size()).isEqualTo(2);
        assertStored("okx", "BTC", "0.000025");
    }

    @Test
    void update_shouldKeepBinanceRates_whenOnlyBinanceSucceeds() {
        seed("okx", "BTC", "0.000025");
        stubCmcError();
        stubOkxError();
        stubBinance(Map.of("BTCUSDC", 50000.0, "USDCUSD", 1.0));

        coordinator.update().join();

        List<CryptoRatesModel> all = cryptoRatesRepository.findAll();
        assertThat(all.size()).isEqualTo(3);
        assertStored("binance", "BTC", "0.000020");
    }

    @Test
    void update_shouldDeactivatePreviousCycleAndKeepHistory() {
        stubOkxError();

        stubCmc(Map.of("BTC", 50000.0), "bitcoin");
        coordinator.update().join();

        stubCmc(Map.of("BTC", 40000.0), "bitcoin");
        coordinator.update().join();

        List<CryptoRatesModel> rows = cryptoRatesRepository.findAll();
        assertThat(rows).hasSize(2);
        assertThat(rows).filteredOn(r -> r.getCurrencyState() == CurrencyState.ACTIVE)
                .singleElement()
                .satisfies(r -> assertThat(r.getPrice()).isEqualByComparingTo("0.000025"));
        assertThat(rows).filteredOn(r -> r.getCurrencyState() == CurrencyState.INACTIVE)
                .singleElement()
                .satisfies(r -> assertThat(r.getPrice()).isEqualByComparingTo("0.00002"));
        assertStored("cmc", "BTC", "0.000025");
    }

    @Test
    void update_shouldKeepExistingRates_whenProviderReturnsNoConfiguredSymbols() {
        seed("cmc", "BTC", "0.00002");
        stubOkxError();
        stubCmc(Map.of("ASD", 0.1), "asdcoin");

        coordinator.update().join();

        List<CryptoRatesModel> all = cryptoRatesRepository.findAll();

        assertStored("cmc", "BTC", "0.00002");
        assertThat(ratesCache.get("cmc", "USD", "ASD")).isEmpty();
    }

    @Test
    void okx_shouldSkipSymbolsMissingFromResponse() {
        stubCmcError();
        stubOkx(Map.of("BTC", 40000.0));

        coordinator.update().join();

        assertStored("okx", "BTC", "0.000025");
        assertThat(ratesCache.get("okx", "USD", "ETH")).isEmpty();
    }

    @Test
    void okx_shouldKeepExistingRates_whenResponseCodeIsNotZero() {
        seed("okx", "BTC", "0.000025");
        stubCmcError();
        wireMock.stubFor(get(urlPathEqualTo(OKX_PATH))
                .willReturn(okJson("{\"code\":\"51001\",\"msg\":\"error\",\"data\":[]}")));

        coordinator.update().join();

        assertStored("okx", "BTC", "0.000025");
    }

    @Test
    void binance_shouldKeepExistingRates_whenProviderFails() {
        seed("binance", "BTC", "0.000020");
        stubCmcError();
        stubOkxError();
        stubBinanceError();

        coordinator.update().join();

        assertStored("binance", "BTC", "0.000020");
    }

    @Test
    void binance_shouldSkipSymbolsMissingFromConfiguredAssets() {
        stubCmcError();
        stubOkxError();

        stubBinance(Map.of("BTCUSDC", 50000.0, "USDCUSD", 1.0, "BTCASD", 5.0));

        coordinator.update().join();

        assertStored("binance", "BTC", "0.000020");
        assertThat(ratesCache.get("binance", "USD", "ASD")).isEmpty();
    }

    @Test
    void binance_shouldKeepExistingRates_whenResponseIsEmpty() {
        seed("binance", "BTC", "0.000020");
        stubCmcError();
        stubOkxError();
        stubBinance(Map.of());

        coordinator.update().join();

        assertStored("binance", "BTC", "0.000020");
    }

    private void seed(String provider, String quote, String price) {
        CurrencyRate rate = createRate(provider, "USD", quote, price);
        saveCrypto(provider, rate);
        cacheCrypto(provider, rate);
    }

    private void assertStored(String provider, String quote, String price) {
        System.out.println(cryptoRatesRepository.findAll().get(0).toString());

        CryptoRatesModel row = cryptoRatesRepository
                .findFirstByProviderAndBaseAndQuoteAndCurrencyStateOrderByUpdatedAtDesc(
                        provider, "USD", quote, CurrencyState.ACTIVE)
                .orElseThrow(() -> new AssertionError("No active DB rate for " + provider + " " + quote));
        assertThat(row.getPrice()).isEqualByComparingTo(price);

        CurrencyRate cached = ratesCache.get(provider, "USD", quote)
                .orElseThrow(() -> new AssertionError("No cached rate for " + provider + " " + quote));
        assertThat(cached.getRate()).isEqualByComparingTo(price);
    }

    private void stubCmc(Map<String, Double> pricesInUsd, String slug) {
        wireMock.stubFor(get(urlPathEqualTo(CMC_PATH)).willReturn(okJson(cmcBody(pricesInUsd, slug))));
    }

    private void stubOkx(Map<String, Double> pricesInUsd) {
        wireMock.stubFor(get(urlPathEqualTo(OKX_PATH)).willReturn(okJson(okxBody(pricesInUsd))));
    }

    private void stubCmcError() {
        wireMock.stubFor(get(urlPathEqualTo(CMC_PATH)).willReturn(serverError()));
    }

    private void stubOkxError() {
        wireMock.stubFor(get(urlPathEqualTo(OKX_PATH)).willReturn(serverError()));
    }

    private void stubBinanceError() {
        wireMock.stubFor(get(urlPathEqualTo(BINANCE_PATH)).willReturn(serverError()));
    }

    private static String cmcBody(Map<String, Double> prices, String slug) {
        String data = prices.entrySet().stream()
                .map(e -> """
                        {"id":1,"name":"%1$s","symbol":"%1$s","slug":"%2$s","is_active":1,
                         "quote":[{"id":2781,"symbol":"USD","price":%3$s}]}""".formatted(e.getKey(), slug, e.getValue()))
                .collect(Collectors.joining(","));

        return """
                {"status":{"timestamp":"2026-08-18T08:00:00.000Z","error_code":0,"error_message":null,"elapsed":1,"credit_count":1},
                 "data":[%s]}""".formatted(data);
    }

    private static String okxBody(Map<String, Double> prices) {
        String data = prices.entrySet().stream()
                .map(e -> "{\"instId\":\"%s-USD\",\"idxPx\":\"%s\",\"ts\":\"%d\"}"
                        .formatted(e.getKey(), e.getValue(), TS.toEpochMilli()))
                .collect(Collectors.joining(","));

        return "{\"code\":\"0\",\"msg\":\"\",\"data\":[" + data + "]}";
    }

    private void stubBinance(Map<String, Double> prices) {
        String body = prices.entrySet().stream()
                .map(e -> """
                        {"symbol":"%s","price":"%s"}
                        """.formatted(e.getKey(), e.getValue()).trim())
                .collect(Collectors.joining(",", "[", "]"));

        wireMock.stubFor(get(urlPathEqualTo(BINANCE_PATH)).willReturn(okJson(body)));
    }
}