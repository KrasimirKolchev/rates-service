package com.krasimirkolchev.ratesservice.integrationTests;

import com.krasimirkolchev.apicommon.enums.RateStatus;
import com.krasimirkolchev.ratesservice.dto.CurrencyRate;
import com.krasimirkolchev.ratesservice.enums.RateType;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.RedisTemplate;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static com.krasimirkolchev.ratesservice.RatesTestsCommon.createRate;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

class RedisRatesCacheIntegrationTest extends BaseIntegrationTest {
    private static final String FIAT_KEY = "pricing:snapshot:fiat:mcc";
    private static final String CMC_KEY = "pricing:snapshot:crypto:cmc";
    private static final String OKX_KEY = "pricing:snapshot:crypto:okx";
    private static final Duration TTL = Duration.ofSeconds(120);

    @Autowired
    private RedisTemplate<String, CurrencyRate> redisTemplate;

    @Test
    void replaceAll_shouldStoreSnapshotAndLiveKeys() {
        ratesCache.replaceAll("mcc", List.of(
                        rate("mcc", "EUR", "0.92"),
                        rate("mcc", "GBP", "0.86")),
                TTL,
                RateType.FIAT);

        assertSnapshot(FIAT_KEY, "USD:EUR", "0.92");
        assertSnapshot(FIAT_KEY, "USD:GBP", "0.86");
        assertThat(redisTemplate.opsForHash().size(FIAT_KEY)).isEqualTo(2);
        assertThat(ratesCache.get("mcc", "USD", "EUR").orElseThrow().getRate())
                .isEqualByComparingTo("0.92");
        assertThat(ratesCache.get("mcc", "USD", "GBP").orElseThrow().getRate())
                .isEqualByComparingTo("0.86");
    }

    @Test
    void replaceAll_shouldStoreCryptoRatesInCryptoSnapshot() {
        ratesCache.replaceAll("cmc", List.of(
                        rate("cmc", "BTC", "0.00001500"),
                        rate("cmc", "ETH", "0.00043000")),
                TTL,
                RateType.CRYPTO);

        assertSnapshot(CMC_KEY, "USD:BTC", "0.00001500");
        assertSnapshot(CMC_KEY, "USD:ETH", "0.00043000");
    }

    @Test
    void replaceAll_shouldReplaceTheSnapshotInsteadOfMergingIt() {
        ratesCache.replaceAll("mcc", List.of(
                        rate("mcc", "EUR", "0.92"),
                        rate("mcc", "GBP", "0.86")),
                TTL,
                RateType.FIAT);
        ratesCache.replaceAll("mcc", List.of(
                        rate("mcc", "EUR", "0.93")),
                TTL,
                RateType.FIAT);

        List<CurrencyRate> snapshot = ratesCache.getAllRates().get(RateType.FIAT).get("mcc");

        assertThat(snapshot).hasSize(1);
        assertThat(snapshot.get(0).getQuote()).isEqualTo("EUR");
        assertThat(snapshot.get(0).getRate()).isEqualByComparingTo("0.93");
    }

    @Test
    void replaceAll_shouldKeepPreviousSnapshot_whenNewListIsEmpty() {
        ratesCache.replaceAll("mcc", List.of(
                        rate("mcc", "EUR", "0.92")),
                TTL,
                RateType.FIAT);

        ratesCache.replaceAll("mcc", List.of(), TTL, RateType.FIAT);

        assertSnapshot(FIAT_KEY, "USD:EUR", "0.92");
    }

    @Test
    void replaceAll_shouldKeepTheLastRate_whenAPairIsDuplicated() {
        ratesCache.replaceAll("mcc", List.of(
                        rate("mcc", "EUR", "0.92"),
                        rate("mcc", "EUR", "0.95")),
                TTL,
                RateType.FIAT);

        assertThat(redisTemplate.opsForHash().size(FIAT_KEY)).isEqualTo(1);
        assertSnapshot(FIAT_KEY, "USD:EUR", "0.95");
    }

    @Test
    void replaceAll_shouldNotLeaveTemporaryKeysBehind() {
        ratesCache.replaceAll("cmc", List.of(
                        rate("cmc", "BTC", "0.000015")),
                TTL,
                RateType.CRYPTO);

        assertThat(redisTemplate.keys("*:tmp")).isEmpty();
        assertThat(ratesCache.getAllRates().get(RateType.CRYPTO).keySet()).containsExactly("cmc");
    }

    @Test
    void replaceAll_shouldTreatProviderNamesCaseInsensitively() {
        ratesCache.replaceAll("MCC", List.of(
                        rate("mcc", "EUR", "0.92")),
                TTL,
                RateType.FIAT);

        assertSnapshot(FIAT_KEY, "USD:EUR", "0.92");
        assertThat(ratesCache.get("mcc", "USD", "EUR")).isPresent();
        assertThat(ratesCache.get("MCC", "usd", "eur")).isPresent();
    }

    @Test
    void replaceAll_shouldKeepProvidersIndependent() {
        ratesCache.replaceAll("cmc", List.of(
                        rate("cmc", "BTC", "0.000015")),
                TTL,
                RateType.CRYPTO);
        ratesCache.replaceAll("okx", List.of(
                        rate("okx", "BTC", "0.00002")),
                TTL,
                RateType.CRYPTO);
        ratesCache.replaceAll("okx", List.of(
                        rate("okx", "BTC", "0.000025")),
                TTL,
                RateType.CRYPTO);

        assertSnapshot(CMC_KEY, "USD:BTC", "0.000015");
        assertSnapshot(OKX_KEY, "USD:BTC", "0.000025");
        assertThat(ratesCache.get("cmc", "USD", "BTC").orElseThrow().getRate())
                .isEqualByComparingTo("0.000015");
        assertThat(ratesCache.get("okx", "USD", "BTC").orElseThrow().getRate())
                .isEqualByComparingTo("0.000025");
    }

    @Test
    void getAllRates_shouldGroupByTypeThenProvider() {
        ratesCache.replaceAll("mcc", List.of(
                        rate("mcc", "EUR", "0.92"),
                        rate("mcc", "GBP", "0.86")),
                TTL,
                RateType.FIAT);
        ratesCache.replaceAll("cmc", List.of(
                        rate("cmc", "BTC", "0.000015")),
                TTL,
                RateType.CRYPTO);
        ratesCache.replaceAll("okx", List.of(
                        rate("okx", "BTC", "0.00002"),
                        rate("okx", "ETH", "0.0004")),
                TTL,
                RateType.CRYPTO);

        Map<RateType, Map<String, List<CurrencyRate>>> all = ratesCache.getAllRates();

        assertThat(all).containsOnlyKeys(RateType.FIAT, RateType.CRYPTO);
        assertThat(all.get(RateType.FIAT)).containsOnlyKeys("mcc");
        assertThat(all.get(RateType.CRYPTO)).containsOnlyKeys("cmc", "okx");
        assertThat(all.get(RateType.FIAT).get("mcc")).extracting(CurrencyRate::getQuote)
                .containsExactlyInAnyOrder("EUR", "GBP");
        assertThat(all.get(RateType.CRYPTO).get("okx")).extracting(CurrencyRate::getQuote)
                .containsExactlyInAnyOrder("BTC", "ETH");
    }

    @Test
    void getAllRates_shouldReturnEmptyGroups_whenNothingIsCached() {
        Map<RateType, Map<String, List<CurrencyRate>>> all = ratesCache.getAllRates();

        assertThat(all).containsOnlyKeys(RateType.FIAT, RateType.CRYPTO);
        assertThat(all.get(RateType.FIAT)).isEmpty();
        assertThat(all.get(RateType.CRYPTO)).isEmpty();
    }

    @Test
    void replaceAll_shouldApplyTheTtlToSnapshotAndLiveKeys() {
        ratesCache.replaceAll("mcc", List.of(
                        rate("mcc", "EUR", "0.92")),
                Duration.ofSeconds(120),
                RateType.FIAT);
        ratesCache.replaceAll("cmc", List.of(
                        rate("cmc", "BTC", "0.000015")),
                Duration.ofSeconds(300),
                RateType.CRYPTO);

        assertThat(redisTemplate.getExpire(FIAT_KEY)).isBetween(110L, 120L);
        assertThat(redisTemplate.getExpire("pricing:live:mcc:USD:EUR")).isBetween(110L, 120L);
        assertThat(redisTemplate.getExpire(CMC_KEY)).isBetween(290L, 300L);
        assertThat(redisTemplate.getExpire("pricing:live:cmc:USD:BTC")).isBetween(290L, 300L);
    }

    @Test
    void replaceAll_shouldExpireSnapshotAndLiveKeysAfterTheTtl() {
        ratesCache.replaceAll("mcc", List.of(
                        rate("mcc", "EUR", "0.92")),
                Duration.ofSeconds(1),
                RateType.FIAT);

        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
            assertThat(ratesCache.get("mcc", "USD", "EUR")).isEmpty();
            assertThat(redisTemplate.hasKey(FIAT_KEY)).isFalse();
            assertThat(ratesCache.getAllRates().get(RateType.FIAT)).isEmpty();
        });
    }

    @Test
    void put_shouldStoreRateUnderLiveKey() {
        ratesCache.put("mcc", rate("mcc", "EUR", "0.92"), TTL);

        assertThat(redisTemplate.hasKey("pricing:live:mcc:USD:EUR")).isTrue();
        assertThat(ratesCache.get("mcc", "USD", "EUR").orElseThrow().getRate())
                .isEqualByComparingTo("0.92");
    }

    @Test
    void get_shouldReturnEmpty_whenRateIsMissing() {
        assertThat(ratesCache.get("mcc", "USD", "EUR")).isEmpty();
    }

    @Test
    void get_shouldRoundTripEveryField() {
        CurrencyRate original = new CurrencyRate("USD", "BTC", new BigDecimal("0.000017441860465116"),
                RateStatus.STALE, "cmc", Instant.parse("2026-08-18T08:00:00.123456789Z"));

        ratesCache.put("cmc", original, TTL);

        assertThat(ratesCache.get("cmc", "USD", "BTC").orElseThrow())
                .usingRecursiveComparison()
                .withComparatorForType(BigDecimal::compareTo, BigDecimal.class)
                .isEqualTo(original);
    }

    private static CurrencyRate rate(String provider, String quote, String value) {
        return createRate(provider, "USD", quote, value);
    }

    private void assertSnapshot(String key, String field, String expectedRate) {
        CurrencyRate rate = (CurrencyRate) redisTemplate.opsForHash().get(key, field);

        assertThat(rate).isNotNull();
        assertThat(rate.getRate()).isEqualByComparingTo(expectedRate);
    }
}

