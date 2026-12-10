package com.krasimirkolchev.ratesservice.service;

import com.krasimirkolchev.apicommon.dto.ConversionResponse;
import com.krasimirkolchev.apicommon.enums.RateStatus;
import com.krasimirkolchev.ratesservice.dto.CurrencyRate;
import com.krasimirkolchev.ratesservice.exception.RateNotFoundException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
public class ConversionServiceImpl implements ConversionService {
    @Value("${conversion.scale}")
    public int conversionScale;
    @Value("${rates.storage.scale}")
    private int storageScale;

    public ConversionResponse convert(CurrencyRate currencyRate, BigDecimal amount) {
        BigDecimal result = amount
                .multiply(currencyRate.getRate())
                .setScale(conversionScale, RoundingMode.HALF_UP);

        return new ConversionResponse(
                currencyRate.getBase(),
                currencyRate.getQuote(),
                amount,
                currencyRate.getRate(),
                result,
                currencyRate.getRateStatus(),
                Instant.now(),
                currencyRate.getProvider());
    }

    public CurrencyRate crossRate(
            CurrencyRate baseUsd,
            CurrencyRate quoteUsd,
            String base,
            String quote) {

        if (baseUsd.getRate().signum() <= 0 || quoteUsd.getRate().signum() <= 0) {
            throw new RateNotFoundException("Unusable rate for %s/%s".formatted(base, quote));
        }

        BigDecimal rate = quoteUsd.getRate().divide(baseUsd.getRate(), conversionScale, RoundingMode.HALF_UP);

        RateStatus status = (baseUsd.getRateStatus() == RateStatus.STALE
                || quoteUsd.getRateStatus() == RateStatus.STALE)
                ? RateStatus.STALE : RateStatus.FRESH;

        String provider = Stream.of(baseUsd.getProvider(), quoteUsd.getProvider())
                .filter(Objects::nonNull)
                .distinct()
                .collect(Collectors.joining("+"));

        Instant ts = baseUsd.getTimestamp().isBefore(quoteUsd.getTimestamp())
                ? baseUsd.getTimestamp() : quoteUsd.getTimestamp();

        return new CurrencyRate(base, quote, rate, status, provider, ts);
    }
}
