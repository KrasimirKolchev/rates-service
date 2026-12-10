package com.krasimirkolchev.ratesservice.persistence;

import com.krasimirkolchev.ratesservice.dto.CurrencyRate;

import java.util.List;
import java.util.Optional;

public interface RatesPersistence {
    Optional<CurrencyRate> findActive(String provider, String base, String quote);

    void replaceAll(String provider, List<CurrencyRate> rates);
}
