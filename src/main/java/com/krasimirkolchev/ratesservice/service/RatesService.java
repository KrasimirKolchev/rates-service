package com.krasimirkolchev.ratesservice.service;

import com.krasimirkolchev.apicommon.dto.BatchConversionRequest;
import com.krasimirkolchev.apicommon.dto.ConversionRequest;
import com.krasimirkolchev.apicommon.dto.ConversionResponse;
import com.krasimirkolchev.ratesservice.dto.CurrencyRate;
import com.krasimirkolchev.ratesservice.enums.RateType;

import java.util.List;
import java.util.Map;

public interface RatesService {
    CurrencyRate getMarketRate(String base, String quote, String provider);

    Map<RateType, Map<String, List<CurrencyRate>>> getAllRates();

    ConversionResponse convert(ConversionRequest conversionRequest, String provider);

    List<ConversionResponse> batchConvert(BatchConversionRequest conversionRequests, String provider);
}
