package com.krasimirkolchev.ratesservice.service;

import com.krasimirkolchev.apicommon.dto.BatchConversionRequest;
import com.krasimirkolchev.apicommon.dto.ConversionRequest;
import com.krasimirkolchev.apicommon.dto.ConversionResponse;
import com.krasimirkolchev.ratesservice.dto.CurrencyRate;
import com.krasimirkolchev.ratesservice.enums.RateType;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

@Service
public class RatesServiceImpl implements RatesService {
    public final RatesQueryService ratesQueryService;
    public final ConversionService conversionService;

    @Autowired
    public RatesServiceImpl(
            RatesQueryService ratesQueryService,
            ConversionService conversionService) {
        this.ratesQueryService = ratesQueryService;
        this.conversionService = conversionService;
    }

    @Override
    public ConversionResponse convert(ConversionRequest conversionRequest, String provider) {
        CurrencyRate currencyRate = ratesQueryService
                .getRate(conversionRequest.fromCurrency(), conversionRequest.toCurrency(), provider);

        return conversionService.convert(currencyRate, conversionRequest.amount());
    }

    @Override
    public List<ConversionResponse> batchConvert(BatchConversionRequest conversionRequests, String provider) {
        List<ConversionResponse> conversionResponse = ratesQueryService
                .batchConvert(conversionRequests, provider);
        return conversionResponse;
    }

    @Override
    public CurrencyRate getMarketRate(String base, String quote, String provider) {
        return ratesQueryService.getRate(base, quote, provider);
    }

    @Override
    public Map<RateType, Map<String, List<CurrencyRate>>> getAllRates() {
        return ratesQueryService.getAllRates();
    }
}
