package com.krasimirkolchev.ratesservice.service;

import com.krasimirkolchev.apicommon.dto.ConversionResponse;
import com.krasimirkolchev.ratesservice.dto.CurrencyRate;

import java.math.BigDecimal;

public interface ConversionService {
    ConversionResponse convert(CurrencyRate currencyRate, BigDecimal amount);

    CurrencyRate crossRate(CurrencyRate baseUsd, CurrencyRate quoteUsd, String base, String quote);
}
