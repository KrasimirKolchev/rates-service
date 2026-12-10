package com.krasimirkolchev.ratesservice.utils;

import com.krasimirkolchev.apicommon.enums.RateStatus;
import com.krasimirkolchev.ratesservice.dto.CurrencyRate;
import com.krasimirkolchev.ratesservice.enums.RateType;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;

@Component
public class RatesFreshnessPolicy {
    private record Limits(Duration maxAge, Duration maxStale) {
        Limits {
            if (maxAge.isNegative() || maxStale.compareTo(maxAge) < 0) {
                throw new IllegalArgumentException(
                        "max-stale (%s) must be >= max-age (%s)".formatted(maxStale, maxAge));
            }
        }
    }

    private final Map<RateType, Limits> limits = new EnumMap<>(RateType.class);
    private final Clock clock;

    @Autowired
    public RatesFreshnessPolicy(
            @Value("${rates.freshness.crypto.max-age}") Duration cryptoMaxAge,
            @Value("${rates.freshness.crypto.max-stale}") Duration cryptoMaxStale,
            @Value("${rates.freshness.fiat.max-age}") Duration fiatMaxAge,
            @Value("${rates.freshness.fiat.max-stale}") Duration fiatMaxStale) {
        this(cryptoMaxAge, cryptoMaxStale, fiatMaxAge, fiatMaxStale, Clock.systemUTC());
    }

    // package-private: lets tests inject a fixed Clock
    RatesFreshnessPolicy(
            Duration cryptoMaxAge,
            Duration cryptoMaxStale,
            Duration fiatMaxAge,
            Duration fiatMaxStale,
            Clock clock) {
        this.limits.put(RateType.CRYPTO, new Limits(cryptoMaxAge, cryptoMaxStale));
        this.limits.put(RateType.FIAT, new Limits(fiatMaxAge, fiatMaxStale));
        this.clock = clock;
    }

    public boolean isFresh(CurrencyRate rate, RateType type) {
        return age(rate).map(a -> a.compareTo(limits.get(type).maxAge()) <= 0).orElse(false);
    }

    public boolean isStale(CurrencyRate rate, RateType type) {
        return age(rate).map(a -> a.compareTo(limits.get(type).maxAge()) > 0
                && a.compareTo(limits.get(type).maxStale()) <= 0).orElse(false);
    }

    public Optional<RateStatus> classify(CurrencyRate rate, RateType type) {
        if (isFresh(rate, type)) return Optional.of(RateStatus.FRESH);
        if (isStale(rate, type)) return Optional.of(RateStatus.STALE);
        return Optional.empty();
    }

    private Optional<Duration> age(CurrencyRate rate) {
        Instant ts = rate.getTimestamp();
        if (ts == null) return Optional.empty();
        Duration age = Duration.between(ts, Instant.now(clock));
        return Optional.of(age.isNegative() ? Duration.ZERO : age);  // tolerate small clock skew
    }
}