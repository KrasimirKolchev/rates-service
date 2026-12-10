package com.krasimirkolchev.ratesservice.utils;

import com.krasimirkolchev.apicommon.enums.RateStatus;
import com.krasimirkolchev.ratesservice.dto.CurrencyRate;
import com.krasimirkolchev.ratesservice.enums.RateType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RatesFreshnessPolicyTest {
    private static final Instant NOW = Instant.parse("2026-10-08T12:00:00Z");
    private static final Duration CRYPTO_MAX_AGE = Duration.ofSeconds(120);
    private static final Duration CRYPTO_MAX_STALE = Duration.ofMinutes(10);
    private static final Duration FIAT_MAX_AGE = Duration.ofMinutes(5);
    private static final Duration FIAT_MAX_STALE = Duration.ofHours(1);

    private RatesFreshnessPolicy policy;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        policy = new RatesFreshnessPolicy(
                CRYPTO_MAX_AGE,
                CRYPTO_MAX_STALE,
                FIAT_MAX_AGE,
                FIAT_MAX_STALE,
                clock);
    }

    private static CurrencyRate rateAged(Duration age) {
        return rateAt(NOW.minus(age));
    }

    private static CurrencyRate rateAt(Instant timestamp) {
        return new CurrencyRate("USD", "BTC", new BigDecimal("0.00001667"),
                RateStatus.FRESH, "cmc", timestamp);
    }

    @Nested
    @DisplayName("crypto limits (max-age 120s, max-stale 10m)")
    class Crypto {

        @Test
        void justCreatedRateIsFresh() {
            CurrencyRate rate = rateAged(Duration.ZERO);

            assertThat(policy.isFresh(rate, RateType.CRYPTO)).isTrue();
            assertThat(policy.isStale(rate, RateType.CRYPTO)).isFalse();
        }

        @Test
        void rateExactlyAtMaxAgeIsStillFresh() {
            CurrencyRate rate = rateAged(CRYPTO_MAX_AGE);

            assertThat(policy.isFresh(rate, RateType.CRYPTO)).isTrue();
            assertThat(policy.isStale(rate, RateType.CRYPTO)).isFalse();
        }

        @Test
        void rateOneSecondPastMaxAgeIsStale() {
            CurrencyRate rate = rateAged(CRYPTO_MAX_AGE.plusSeconds(1));

            assertThat(policy.isFresh(rate, RateType.CRYPTO)).isFalse();
            assertThat(policy.isStale(rate, RateType.CRYPTO)).isTrue();
        }

        @Test
        void rateExactlyAtMaxStaleIsStillStale() {
            CurrencyRate rate = rateAged(CRYPTO_MAX_STALE);

            assertThat(policy.isFresh(rate, RateType.CRYPTO)).isFalse();
            assertThat(policy.isStale(rate, RateType.CRYPTO)).isTrue();
        }

        @Test
        void rateOneSecondPastMaxStaleIsExpired() {
            CurrencyRate rate = rateAged(CRYPTO_MAX_STALE.plusSeconds(1));

            assertThat(policy.isFresh(rate, RateType.CRYPTO)).isFalse();
            assertThat(policy.isStale(rate, RateType.CRYPTO)).isFalse();
        }
    }

    @Nested
    @DisplayName("fiat limits (max-age 5m, max-stale 1h)")
    class Fiat {

        @Test
        void rateExactlyAtMaxAgeIsStillFresh() {
            CurrencyRate rate = rateAged(FIAT_MAX_AGE);

            assertThat(policy.isFresh(rate, RateType.FIAT)).isTrue();
            assertThat(policy.isStale(rate, RateType.FIAT)).isFalse();
        }

        @Test
        void rateOneSecondPastMaxAgeIsStale() {
            CurrencyRate rate = rateAged(FIAT_MAX_AGE.plusSeconds(1));

            assertThat(policy.isFresh(rate, RateType.FIAT)).isFalse();
            assertThat(policy.isStale(rate, RateType.FIAT)).isTrue();
        }

        @Test
        void rateOneSecondPastMaxStaleIsExpired() {
            CurrencyRate rate = rateAged(FIAT_MAX_STALE.plusSeconds(1));

            assertThat(policy.isFresh(rate, RateType.FIAT)).isFalse();
            assertThat(policy.isStale(rate, RateType.FIAT)).isFalse();
        }
    }

    @Test
    @DisplayName("same age is classified differently per rate type")
    void limitsAreIndependentPerType() {
        CurrencyRate threeMinutesOld = rateAged(Duration.ofMinutes(3));

        assertThat(policy.isFresh(threeMinutesOld, RateType.CRYPTO)).isFalse();
        assertThat(policy.isStale(threeMinutesOld, RateType.CRYPTO)).isTrue();

        assertThat(policy.isFresh(threeMinutesOld, RateType.FIAT)).isTrue();
        assertThat(policy.isStale(threeMinutesOld, RateType.FIAT)).isFalse();
    }

    @Nested
    @DisplayName("classify")
    class Classify {

        @Test
        void returnsFreshForFreshRate() {
            assertThat(policy.classify(rateAged(Duration.ofSeconds(30)), RateType.CRYPTO))
                    .contains(RateStatus.FRESH);
        }

        @Test
        void returnsStaleForStaleRate() {
            assertThat(policy.classify(rateAged(Duration.ofMinutes(5)), RateType.CRYPTO))
                    .contains(RateStatus.STALE);
        }

        @Test
        void returnsEmptyForExpiredRate() {
            assertThat(policy.classify(rateAged(Duration.ofMinutes(11)), RateType.CRYPTO))
                    .isEmpty();
        }

        @Test
        void doesNotMutateTheRate() {
            CurrencyRate rate = rateAged(Duration.ofMinutes(5));

            policy.classify(rate, RateType.CRYPTO);

            assertThat(rate.getRateStatus()).isEqualTo(RateStatus.FRESH); // unchanged from construction
        }
    }

    @Nested
    @DisplayName("edge cases")
    class EdgeCases {

        @ParameterizedTest
        @EnumSource(RateType.class)
        void nullTimestampIsTreatedAsExpired(RateType type) {
            CurrencyRate rate = rateAt(null);

            assertThat(policy.isFresh(rate, type)).isFalse();
            assertThat(policy.isStale(rate, type)).isFalse();
            assertThat(policy.classify(rate, type)).isEmpty();
        }

        @ParameterizedTest
        @EnumSource(RateType.class)
        void futureTimestampIsTreatedAsAgeZero(RateType type) {
            CurrencyRate rate = rateAt(NOW.plusSeconds(30)); // clock skew with the provider

            assertThat(policy.isFresh(rate, type)).isTrue();
            assertThat(policy.isStale(rate, type)).isFalse();
            assertThat(policy.classify(rate, type)).contains(RateStatus.FRESH);
        }

        @ParameterizedTest
        @EnumSource(RateType.class)
        void freshAndStaleAreNeverBothTrue(RateType type) {
            for (long seconds = 0; seconds <= 4000; seconds += 7) {
                CurrencyRate rate = rateAged(Duration.ofSeconds(seconds));

                assertThat(policy.isFresh(rate, type) && policy.isStale(rate, type))
                        .as("age %ds must not be both fresh and stale", seconds)
                        .isFalse();
            }
        }
    }

    @Nested
    @DisplayName("configuration validation")
    class Validation {

        @Test
        void rejectsCryptoMaxStaleSmallerThanMaxAge() {
            assertThatThrownBy(() -> new RatesFreshnessPolicy(
                    Duration.ofMinutes(5),
                    Duration.ofMinutes(1),
                    FIAT_MAX_AGE,
                    FIAT_MAX_STALE,
                    Clock.fixed(NOW, ZoneOffset.UTC)))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("max-stale");
        }

        @Test
        void rejectsFiatMaxStaleSmallerThanMaxAge() {
            assertThatThrownBy(() -> new RatesFreshnessPolicy(
                    CRYPTO_MAX_AGE,
                    CRYPTO_MAX_STALE,
                    Duration.ofHours(2),
                    Duration.ofHours(1),
                    Clock.fixed(NOW, ZoneOffset.UTC)))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("max-stale");
        }

        @Test
        void rejectsNegativeMaxAge() {
            assertThatThrownBy(() -> new RatesFreshnessPolicy(
                    Duration.ofSeconds(-1),
                    CRYPTO_MAX_STALE,
                    FIAT_MAX_AGE,
                    FIAT_MAX_STALE,
                    Clock.fixed(NOW, ZoneOffset.UTC)))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        void acceptsMaxStaleEqualToMaxAge() {
            // no stale window at all: anything past max-age is expired
            RatesFreshnessPolicy strict = new RatesFreshnessPolicy(
                    CRYPTO_MAX_AGE,
                    CRYPTO_MAX_AGE,
                    FIAT_MAX_AGE,
                    FIAT_MAX_STALE,
                    Clock.fixed(NOW, ZoneOffset.UTC));

            assertThat(strict.classify(rateAged(CRYPTO_MAX_AGE), RateType.CRYPTO))
                    .contains(RateStatus.FRESH);
            assertThat(strict.classify(rateAged(CRYPTO_MAX_AGE.plusSeconds(1)), RateType.CRYPTO))
                    .isEmpty();
        }
    }
}