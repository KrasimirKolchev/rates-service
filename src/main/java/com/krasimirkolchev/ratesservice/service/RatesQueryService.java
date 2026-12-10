package com.krasimirkolchev.ratesservice.service;

import com.krasimirkolchev.apicommon.dto.BatchConversionRequest;
import com.krasimirkolchev.apicommon.dto.ConversionResponse;
import com.krasimirkolchev.ratesservice.dto.CurrencyRate;
import com.krasimirkolchev.ratesservice.enums.RateType;

import java.util.List;
import java.util.Map;

public interface RatesQueryService {
    CurrencyRate getRate(String base, String quote, String provider);

    Map<RateType, Map<String, List<CurrencyRate>>> getAllRates();

    List<ConversionResponse> batchConvert(BatchConversionRequest conversionRequests, String provider);
}
