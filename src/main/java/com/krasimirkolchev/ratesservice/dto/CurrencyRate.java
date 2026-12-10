package com.krasimirkolchev.ratesservice.dto;

import com.krasimirkolchev.apicommon.enums.RateStatus;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;

@Data
@NoArgsConstructor
public class CurrencyRate {
    private String base;
    private String quote;
    private BigDecimal rate;
    private RateStatus rateStatus;
    private String provider;
    private Instant timestamp;

    public CurrencyRate(
            String base,
            String quote,
            BigDecimal rate,
            RateStatus rateStatus,
            String provider,
            Instant timestamp) {
        this.base = base;
        this.quote = quote;
        this.rate = rate;
        this.rateStatus = rateStatus;
        this.provider = provider;
        this.timestamp = timestamp;
    }
}
