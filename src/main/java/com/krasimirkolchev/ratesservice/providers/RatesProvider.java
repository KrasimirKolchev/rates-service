package com.krasimirkolchev.ratesservice.providers;

import com.krasimirkolchev.ratesservice.dto.CurrencyRate;

import java.util.List;

public interface RatesProvider {
    String getProvider();

    List<CurrencyRate> fetchRates();
}
