package com.krasimirkolchev.ratesservice.integrationTests;

import com.krasimirkolchev.ratesservice.dto.CurrencyRate;
import com.krasimirkolchev.ratesservice.enums.CurrencyState;
import com.krasimirkolchev.ratesservice.enums.RateType;
import com.krasimirkolchev.ratesservice.persistence.FiatRatesModel;
import com.krasimirkolchev.ratesservice.schedulers.CryptoRateScheduler;
import com.krasimirkolchev.ratesservice.schedulers.FiatRateScheduler;
import com.krasimirkolchev.ratesservice.schedulers.FiatRatesUpdateCoordinator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.krasimirkolchev.ratesservice.RatesTestsCommon.createRate;
import static org.assertj.core.api.Assertions.assertThat;

class MCCRatesProviderIntegrationTest extends BaseIntegrationTest {
    private static final String MCC_ENDPOINT = "/api/latest.json";
    @MockitoBean
    private FiatRateScheduler fiatRateScheduler;
    @MockitoBean
    private CryptoRateScheduler cryptoRateScheduler;
    @Autowired
    private FiatRatesUpdateCoordinator updateCoordinator;

    @BeforeEach
    void setUp() {
        wireMock.resetAll();
    }

    @Test
    void update_shouldPersistAndCacheRates_whenProviderResponseIsValid() {
        stubProvider("""
                {
                  "base": "USD",
                  "rates": {
                    "EUR": 1.17,
                    "GBP": 0.86
                  },
                  "ts": "2026-08-18T07:00:00Z"
                }
                """);

        updateCoordinator.update().join();

        Optional<FiatRatesModel> eur = fiatRatesRepository
                .findFirstByProviderAndBaseAndQuoteAndCurrencyStateOrderByUpdatedAtDesc(
                        "mcc",
                        "USD",
                        "EUR",
                        CurrencyState.ACTIVE);

        Optional<FiatRatesModel> gbp = fiatRatesRepository
                .findFirstByProviderAndBaseAndQuoteAndCurrencyStateOrderByUpdatedAtDesc(
                        "mcc",
                        "USD",
                        "GBP",
                        CurrencyState.ACTIVE);

        assertThat(eur).isPresent();
        assertThat(eur.get().getPrice()).isEqualByComparingTo("1.17");
        assertThat(eur.get().getUpdatedAt()).isEqualTo(Instant.parse("2026-08-18T07:00:00Z"));

        assertThat(gbp).isPresent();
        assertThat(gbp.get().getPrice()).isEqualByComparingTo("0.86");

        Optional<CurrencyRate> cachedEur = ratesCache.get("mcc", "USD", "EUR");
        Optional<CurrencyRate> cachedGbp = ratesCache.get("mcc", "USD", "GBP");

        assertThat(cachedEur).isPresent();
        assertThat(cachedEur.get().getRate()).isEqualByComparingTo("1.17");

        assertThat(cachedGbp).isPresent();
        assertThat(cachedGbp.get().getRate()).isEqualByComparingTo("0.86");

        Map<RateType, Map<String, List<CurrencyRate>>> allRates = ratesCache.getAllRates();
        Map<String, List<CurrencyRate>> fiatRates = allRates.get(RateType.FIAT);
        List<CurrencyRate> snapshot = fiatRates.get("mcc");

        assertThat(snapshot)
                .extracting(CurrencyRate::getQuote)
                .containsExactlyInAnyOrder("EUR", "GBP");

        wireMock.verify(1, getRequestedFor(urlPathEqualTo(MCC_ENDPOINT)));
    }

    @Test
    void update_shouldProcessMultipleConfiguredCurrencies() {
        stubProvider("""
                {
                  "base": "USD",
                  "rates": {
                    "EUR": 1.17,
                    "GBP": 0.86,
                    "JPY": 147.25,
                    "CHF": 0.80
                  },
                  "ts": "2026-08-18T07:00:00Z"
                }
                """);

        updateCoordinator.update().join();

        Map<RateType, Map<String, List<CurrencyRate>>> allRates = ratesCache.getAllRates();
        Map<String, List<CurrencyRate>> fiatRates = allRates.get(RateType.FIAT);
        List<CurrencyRate> snapshot = fiatRates.get("mcc");

        assertThat(snapshot)
                .extracting(CurrencyRate::getQuote)
                .containsExactlyInAnyOrder("EUR", "GBP");

        assertThat(fiatRatesRepository
                .findFirstByProviderAndBaseAndQuoteAndCurrencyStateOrderByUpdatedAtDesc(
                        "mcc",
                        "USD",
                        "EUR",
                        CurrencyState.ACTIVE))
                .isPresent();

        assertThat(fiatRatesRepository
                .findFirstByProviderAndBaseAndQuoteAndCurrencyStateOrderByUpdatedAtDesc(
                        "mcc",
                        "USD",
                        "GBP", CurrencyState.ACTIVE))
                .isPresent();

        assertThat(fiatRatesRepository
                .findFirstByProviderAndBaseAndQuoteAndCurrencyStateOrderByUpdatedAtDesc(
                        "mcc",
                        "USD",
                        "JPY",
                        CurrencyState.ACTIVE))
                .isEmpty();

        assertThat(fiatRatesRepository
                .findFirstByProviderAndBaseAndQuoteAndCurrencyStateOrderByUpdatedAtDesc(
                        "mcc",
                        "USD",
                        "CHF",
                        CurrencyState.ACTIVE))
                .isEmpty();
    }

    @Test
    void update_shouldNotReplaceExistingState_whenProviderResponseIsMalformed() {
        createExistingRate();

        stubProvider("""
                {
                  "base": "USD",
                  "rates":
                """);

        updateCoordinator.update().join();

        assertExistingRate();
    }

    @Test
    void update_shouldNotReplaceExistingState_whenProviderReturnsServerError() {
        createExistingRate();

        wireMock.stubFor(get(urlPathEqualTo(MCC_ENDPOINT))
                .willReturn(aResponse().withStatus(500)));

        updateCoordinator.update().join();

        assertExistingRate();

        wireMock.verify(1, getRequestedFor(urlPathEqualTo(MCC_ENDPOINT)));
    }

    @Test
    void update_shouldNotReplaceExistingState_whenProviderTimesOut() {
        createExistingRate();

        wireMock.stubFor(get(urlPathEqualTo(MCC_ENDPOINT))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withFixedDelay(2_000)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {
                                  "base": "USD",
                                  "rates": {
                                    "EUR": 1.25
                                  },
                                  "ts": "2026-08-18T07:00:00Z"
                                }
                                """)
                )
        );

        updateCoordinator.update().join();

        assertExistingRate();

        wireMock.verify(1, getRequestedFor(urlPathEqualTo(MCC_ENDPOINT)));
    }

    private void stubProvider(String response) {
        wireMock.stubFor(get(urlPathEqualTo(MCC_ENDPOINT))
                .willReturn(okJson(response)));
    }

    private void createExistingRate() {
        CurrencyRate existingRate = createRate(
                "mcc",
                "USD",
                "EUR","1.10",
                Instant.parse("2026-08-18T06:00:00Z")
        );

        fiatRatesPersistence.replaceAll("mcc", List.of(existingRate));

        ratesCache.replaceAll("mcc", List.of(existingRate), Duration.ofMinutes(5), RateType.FIAT);
    }

    private void assertExistingRate() {
        Optional<FiatRatesModel> persisted =
                fiatRatesRepository.findFirstByProviderAndBaseAndQuoteAndCurrencyStateOrderByUpdatedAtDesc(
                        "mcc",
                        "USD",
                        "EUR",
                        CurrencyState.ACTIVE
                );

        assertThat(persisted).isPresent();
        assertThat(persisted.get().getPrice()).isEqualByComparingTo("1.10");
        assertThat(persisted.get().getUpdatedAt()).isEqualTo(Instant.parse("2026-08-18T06:00:00Z"));

        Optional<CurrencyRate> cached = ratesCache.get("mcc", "USD", "EUR");

        assertThat(cached).isPresent();
        assertThat(cached.get().getRate()).isEqualByComparingTo("1.10");

        Map<RateType, Map<String, List<CurrencyRate>>> allRates = ratesCache.getAllRates();
        Map<String, List<CurrencyRate>> fiatRates = allRates.get(RateType.FIAT);
        List<CurrencyRate> snapshot = fiatRates.get("mcc");

        assertThat(snapshot).hasSize(1);
        assertThat(snapshot.get(0).getBase()).isEqualTo("USD");
        assertThat(snapshot.get(0).getQuote()).isEqualTo("EUR");
        assertThat(snapshot.get(0).getRate()).isEqualByComparingTo("1.10");
    }
}
