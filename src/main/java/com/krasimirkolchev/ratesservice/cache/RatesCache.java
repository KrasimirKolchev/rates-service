package com.krasimirkolchev.ratesservice.cache;

import com.krasimirkolchev.ratesservice.dto.CurrencyRate;
import com.krasimirkolchev.ratesservice.enums.RateType;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public interface RatesCache {
    Optional<CurrencyRate> get(String provider, String base, String quote);

    void put(String provider, CurrencyRate rate, Duration ttl);

    void replaceAll(String provider, List<CurrencyRate> rates, Duration ttl, RateType rateType);

    Map<RateType, Map<String, List<CurrencyRate>>> getAllRates();
}
