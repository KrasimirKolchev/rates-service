package com.krasimirkolchev.ratesservice;

import com.krasimirkolchev.apicommon.enums.RateStatus;
import com.krasimirkolchev.ratesservice.dto.CurrencyRate;
import com.krasimirkolchev.ratesservice.enums.CurrencyState;
import com.krasimirkolchev.ratesservice.persistence.CryptoRatesModel;
import com.krasimirkolchev.ratesservice.persistence.FiatRatesModel;

import java.math.BigDecimal;
import java.time.Instant;

public class RatesTestsCommon {

    public static CurrencyRate createRate(String provider, String base, String quote, String rate) {
        return new CurrencyRate(base, quote, new BigDecimal(rate), RateStatus.FRESH, provider, Instant.now());
    }

    public static CurrencyRate createRate(String provider, String base, String quote, String rate, Instant instant) {
        CurrencyRate currencyRate = createRate(provider, base, quote, rate);
        currencyRate.setTimestamp(instant);
        return currencyRate;
    }

    public static FiatRatesModel createFiatRatesModel(String provider,
                                                      String base,
                                                      String quote,
                                                      String rate,
                                                      CurrencyState state) {
        return new FiatRatesModel(provider, base, quote, new BigDecimal(rate), Instant.now(), state);
    }

    public static CryptoRatesModel createCryptoRatesModel(String provider,
                                                          String base,
                                                          String quote,
                                                          String rate,
                                                          CurrencyState state) {
        return new CryptoRatesModel(provider, base, quote, new BigDecimal(rate), Instant.now(), state);
    }
}
