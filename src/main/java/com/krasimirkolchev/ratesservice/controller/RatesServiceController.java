package com.krasimirkolchev.ratesservice.controller;

import com.krasimirkolchev.apicommon.dto.BatchConversionRequest;
import com.krasimirkolchev.apicommon.dto.ConversionRequest;
import com.krasimirkolchev.apicommon.dto.ConversionResponse;
import com.krasimirkolchev.ratesservice.dto.CurrencyRate;
import com.krasimirkolchev.ratesservice.enums.RateType;
import com.krasimirkolchev.ratesservice.service.RatesService;
import jakarta.validation.Valid;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@Slf4j
@RestController
@RequestMapping("/api/rates")
public class RatesServiceController {
    private final RatesService ratesService;

    @Autowired
    public RatesServiceController(RatesService ratesService) {
        this.ratesService = ratesService;
    }


    @GetMapping("/rate/{base}/{quote}")
    @ResponseStatus(HttpStatus.OK)
    public CurrencyRate getRate(@PathVariable String base,
                                @PathVariable String quote,
                                @RequestParam(required = false) String provider) {
        CurrencyRate rates = ratesService.getMarketRate(base, quote, provider);

        return rates;
    }

    @GetMapping("/all")
    @ResponseStatus(HttpStatus.OK)
    public Map<RateType, Map<String, List<CurrencyRate>>> getAllRates() {
        Map<RateType, Map<String, List<CurrencyRate>>> allRates = ratesService.getAllRates();

        return allRates;
    }

    @PostMapping("/convert")
    @ResponseStatus(HttpStatus.OK)
    public ConversionResponse convert(@Valid @RequestBody ConversionRequest conversionRequest,
                                      @RequestParam(required = false) String provider) {
        ConversionResponse response = ratesService.convert(conversionRequest, provider);
        return response;
    }

    @PostMapping("/batchConvert")
    @ResponseStatus(HttpStatus.OK)
    public List<ConversionResponse> batchConvert(@Valid @RequestBody BatchConversionRequest conversionRequests,
                                                 @RequestParam(required = false) String provider) {
        return ratesService.batchConvert(conversionRequests, provider);
    }

}
