package com.krasimirkolchev.ratesservice.integrationTests;

import com.krasimirkolchev.ratesservice.dto.CurrencyRate;
import com.krasimirkolchev.ratesservice.enums.CurrencyState;
import com.krasimirkolchev.ratesservice.enums.RateType;
import com.krasimirkolchev.ratesservice.persistence.CryptoRatesModel;
import com.krasimirkolchev.ratesservice.schedulers.CryptoRateScheduler;
import com.krasimirkolchev.ratesservice.schedulers.CryptoRatesUpdateCoordinator;
import com.krasimirkolchev.ratesservice.schedulers.FiatRateScheduler;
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

class CMCRatesProviderIntegrationTest extends BaseIntegrationTest {
    private static final String CMC_ENDPOINT = "/v2/cryptocurrency/quotes/latest";
    private static final Instant PROVIDER_TIMESTAMP = Instant.parse("2026-08-18T08:00:00.000Z");
    @MockitoBean
    private FiatRateScheduler fiatRateScheduler;
    @MockitoBean
    private CryptoRateScheduler cryptoRateScheduler;
    @Autowired
    private CryptoRatesUpdateCoordinator updateCoordinator;

    @BeforeEach
    void setUp() {
        wireMock.resetAll();
    }

    @Test
    void update_shouldPersistAndCacheRates_whenProviderResponseIsValid() {
        stubValidResponse("""
                {
                  "status": {
                    "timestamp": "2026-08-18T08:00:00.000Z",
                    "error_code": 0,
                    "error_message": null,
                    "elapsed": 10,
                    "credit_count": 1
                  },
                  "data": [
                    {
                      "id": 1,
                      "name": "Bitcoin",
                      "symbol": "BTC",
                      "slug": "bitcoin",
                      "is_active": 1,
                      "quote": [
                        {
                          "id": 2781,
                          "symbol": "USD",
                          "price": 50000.0,
                          "last_updated": "2026-08-18T08:00:00.000Z"
                        }
                      ]
                    }
                  ]
                }
                """);

        updateCoordinator.update().join();
        Optional<CryptoRatesModel> persisted = cryptoRatesRepository
                .findFirstByProviderAndBaseAndQuoteAndCurrencyStateOrderByUpdatedAtDesc(
                        "cmc",
                        "USD",
                        "BTC",
                        CurrencyState.ACTIVE);

        assertThat(persisted).isPresent();
        assertThat(persisted.get().getProvider()).isEqualTo("cmc");
        assertThat(persisted.get().getBase()).isEqualTo("USD");
        assertThat(persisted.get().getQuote()).isEqualTo("BTC");
        assertThat(persisted.get().getPrice()).isEqualByComparingTo("0.00002000");
        assertThat(persisted.get().getUpdatedAt()).isEqualTo(PROVIDER_TIMESTAMP);

        Optional<CurrencyRate> cached = ratesCache.get("cmc", "USD", "BTC");

        assertThat(cached).isPresent();
        assertThat(cached.get().getProvider()).isEqualTo("cmc");
        assertThat(cached.get().getBase()).isEqualTo("USD");
        assertThat(cached.get().getQuote()).isEqualTo("BTC");
        assertThat(cached.get().getRate()).isEqualByComparingTo("0.00002000");
        assertThat(cached.get().getTimestamp()).isEqualTo(PROVIDER_TIMESTAMP);

        wireMock.verify(getRequestedFor(urlPathEqualTo(CMC_ENDPOINT)));
    }

    @Test
    void update_shouldProcessMultipleConfiguredCurrencies() {
        stubValidResponse("""
                {
                  "status": {
                    "timestamp": "2026-08-18T08:00:00.000Z",
                    "error_code": 0,
                    "error_message": null,
                    "elapsed": 10,
                    "credit_count": 1
                  },
                  "data": [
                    {
                      "id": 1,
                      "name": "Bitcoin",
                      "symbol": "BTC",
                      "slug": "bitcoin",
                      "is_active": 1,
                      "quote": [
                        {
                          "id": 2781,
                          "symbol": "USD",
                          "price": 50000.0,
                          "last_updated": "2026-08-18T08:00:00.000Z"
                        }
                      ]
                    },
                    {
                      "id": 1027,
                      "name": "Ethereum",
                      "symbol": "ETH",
                      "slug": "ethereum",
                      "is_active": 1,
                      "quote": [
                        {
                          "id": 2781,
                          "symbol": "USD",
                          "price": 2500.0,
                          "last_updated": "2026-08-18T08:00:00.000Z"
                        }
                      ]
                    },
                    {
                      "id": 102,
                      "name": "Dogecoin",
                      "symbol": "DOGE",
                      "slug": "dogecoin",
                      "is_active": 0,
                      "quote": [
                        {
                          "id": 2781,
                          "symbol": "USD",
                          "price": 2500.0,
                          "last_updated": "2026-08-18T08:00:00.000Z"
                        }
                      ]
                    },
                    {
                      "id": 103,
                      "name": "Dogecoin2",
                      "symbol": "DOGE2",
                      "slug": "dogecoin2",
                      "is_active": 1,
                      "quote": [
                        {
                          "id": 2781,
                          "symbol": "USD",
                          "price": 2500.0,
                          "last_updated": "2026-08-18T08:00:00.000Z"
                        }
                      ]
                    }
                  ]
                }
                """);

        updateCoordinator.update().join();

        Optional<CryptoRatesModel> btc = cryptoRatesRepository
                .findFirstByProviderAndBaseAndQuoteAndCurrencyStateOrderByUpdatedAtDesc(
                        "cmc",
                        "USD",
                        "BTC",
                        CurrencyState.ACTIVE);

        Optional<CryptoRatesModel> eth = cryptoRatesRepository
                .findFirstByProviderAndBaseAndQuoteAndCurrencyStateOrderByUpdatedAtDesc(
                        "cmc",
                        "USD",
                        "ETH",
                        CurrencyState.ACTIVE);

        assertThat(btc).isPresent();
        assertThat(eth).isPresent();

        assertThat(btc.get().getPrice()).isEqualByComparingTo("0.00002000");
        assertThat(eth.get().getPrice()).isEqualByComparingTo("0.00040000");

        Optional<CurrencyRate> cachedBtc = ratesCache.get("cmc", "USD", "BTC");
        Optional<CurrencyRate> cachedEth = ratesCache.get("cmc", "USD", "ETH");

        assertThat(cachedBtc).isPresent();
        assertThat(cachedBtc.get().getRate()).isEqualByComparingTo("0.00002000");

        assertThat(cachedEth).isPresent();
        assertThat(cachedEth.get().getRate()).isEqualByComparingTo("0.00040000");

        wireMock.verify(getRequestedFor(urlPathEqualTo(CMC_ENDPOINT)));
    }

    @Test
    void update_shouldHandleProviderApplicationError_withoutReplacingExistingRates() {
        createExistingRate();

        wireMock.stubFor(get(urlPathEqualTo(CMC_ENDPOINT))
                .willReturn(okJson("""
                        {
                          "status": {
                            "timestamp": "2026-08-18T08:00:00.000Z",
                            "error_code": 1006,
                            "error_message": "Plan credit limit exceeded",
                            "elapsed": 1,
                            "credit_count": 1
                          },
                          "data": []
                        }
                        """)));

        updateCoordinator.update().join();

        assertExistingRate();

        wireMock.verify(getRequestedFor(urlPathEqualTo(CMC_ENDPOINT)));
    }

    @Test
    void update_shouldHandleHttpServerError_withoutReplacingExistingRates() {
        createExistingRate();

        wireMock.stubFor(get(urlPathEqualTo(CMC_ENDPOINT))
                .willReturn(aResponse()
                        .withStatus(500)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {
                                  "status": {
                                    "timestamp": "2026-08-18T08:00:00.000Z",
                                    "error_code": 500,
                                    "error_message": "Internal server error"
                                  }
                                }
                                """)));

        updateCoordinator.update().join();

        assertExistingRate();

        wireMock.verify(getRequestedFor(urlPathEqualTo(CMC_ENDPOINT)));
    }

    @Test
    void update_shouldHandleMalformedProviderResponse_withoutReplacingExistingRates() {
        createExistingRate();

        wireMock.stubFor(get(urlPathEqualTo(CMC_ENDPOINT))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {
                                  "status": {
                                    "timestamp": "2026-08-18T08:00:00.000Z",
                                    "error_code": 0
                                  },
                                  "data": [
                                """)));

        updateCoordinator.update().join();

        assertExistingRate();

        wireMock.verify(getRequestedFor(urlPathEqualTo(CMC_ENDPOINT)));
    }

    @Test
    void update_shouldHandleProviderTimeout_withoutReplacingExistingRates() {
        createExistingRate();

        wireMock.stubFor(get(urlPathEqualTo(CMC_ENDPOINT))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withFixedDelay(2_000)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {
                                  "status": {
                                    "timestamp": "2026-08-18T08:00:00.000Z",
                                    "error_code": 0
                                  },
                                  "data": []
                                }
                                """)));

        updateCoordinator.update().join();

        assertExistingRate();

        wireMock.verify(getRequestedFor(urlPathEqualTo(CMC_ENDPOINT)));
    }

    private void createExistingRate() {
        CurrencyRate existingRate = createRate(
                "cmc",
                "USD",
                "BTC", "0.00002000",
                PROVIDER_TIMESTAMP);

        cryptoRatesPersistence.replaceAll("cmc", List.of(existingRate));
        ratesCache.replaceAll("cmc", List.of(existingRate), Duration.ofSeconds(60), RateType.CRYPTO);
    }

    private void stubValidResponse(String response) {
        wireMock.stubFor(get(urlPathEqualTo(CMC_ENDPOINT))
                .withQueryParam("convert", equalTo("USD"))
                .willReturn(okJson(response)));
    }

    private void assertExistingRate() {
        Optional<CryptoRatesModel> persisted =
                cryptoRatesRepository.findFirstByProviderAndBaseAndQuoteAndCurrencyStateOrderByUpdatedAtDesc(
                        "cmc",
                        "USD",
                        "BTC",
                        CurrencyState.ACTIVE
                );

        assertThat(persisted).isPresent();
        assertThat(persisted.get().getPrice()).isEqualByComparingTo("0.00002000");
        assertThat(persisted.get().getUpdatedAt()).isEqualTo(PROVIDER_TIMESTAMP);

        Optional<CurrencyRate> cached = ratesCache.get("cmc", "USD", "BTC");

        assertThat(cached).isPresent();
        assertThat(cached.get().getRate()).isEqualByComparingTo("0.00002000");

        Map<RateType, Map<String, List<CurrencyRate>>> allRates = ratesCache.getAllRates();
        Map<String, List<CurrencyRate>> fiatRates = allRates.get(RateType.CRYPTO);
        List<CurrencyRate> snapshot = fiatRates.get("cmc");

        assertThat(snapshot).hasSize(1);
        assertThat(snapshot.get(0).getBase()).isEqualTo("USD");
        assertThat(snapshot.get(0).getQuote()).isEqualTo("BTC");
        assertThat(snapshot.get(0).getRate()).isEqualByComparingTo("0.00002000");
    }
}
