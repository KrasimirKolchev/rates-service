package com.krasimirkolchev.ratesservice.integrationTests;

import com.krasimirkolchev.apicommon.dto.BatchConversionRequest;
import com.krasimirkolchev.apicommon.dto.ConversionRequest;
import com.krasimirkolchev.apicommon.dto.ConversionResponse;
import com.krasimirkolchev.apicommon.enums.RateStatus;
import com.krasimirkolchev.ratesservice.service.RatesService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static com.krasimirkolchev.ratesservice.RatesTestsCommon.createRate;
import static org.assertj.core.api.Assertions.assertThat;

class RatesConversionIntegrationTest extends BaseIntegrationTest {
    @Autowired
    private RatesService ratesService;

    @BeforeEach
    void setUp() {
        saveFiat(createRate("mcc", "USD", "GBP", "0.86"),
                createRate("mcc", "USD", "EUR", "1.17"),
                createRate("mcc", "USD", "CZK", "20.84"));
        saveCrypto("cmc", createRate("cmc", "USD", "BTC", "0.00001500"),
                createRate("cmc", "USD", "ETH", "0.00043000"));

    }

    @Test
    void convert_shouldConvertFiatToFiat() {
        ConversionResponse response = ratesService.convert(
                new ConversionRequest("USD", "GBP", new BigDecimal("100")), "mcc");

        assertConversion(
                response,
                "USD",
                "GBP",
                "100",
                "0.86",
                "86.00000000",
                RateStatus.FRESH,
                "mcc");
    }

    @Test
    void convert_shouldConvertCryptoToCrypto_usingTheSameProviderForBoth() {
        // 0.00043 / 0.000015 = 28.6666...; 2 x 28.666666666666666667 = 57.33333333 (rounded once, at the end)
        ConversionResponse response = convert("BTC", "ETH", "2", "cmc");

        assertConversion(
                response,
                "BTC",
                "ETH",
                "2",
                "28.66666667",
                "57.33333334",
                RateStatus.FRESH,
                "cmc");

    }

    @Test
    void convert_shouldConvertFiatToCrypto_usingMccAndTheCryptoProvider() {
        // 0.000015 / 0.86 = 0.000017441860465116...; 100 x that = 0.00174419
        ConversionResponse response = convert("GBP", "BTC", "100", "cmc");

        assertConversion(
                response,
                "GBP",
                "BTC",
                "100",
                "0.00001744",
                "0.00174400",
                RateStatus.FRESH,
                "mcc+cmc");
    }

    @Test
    void convert_shouldConvertCryptoToFiat_usingTheCryptoProviderAndMcc() {
        // 0.86 / 0.000015 = 57333.3333...; 2 x 57333.33333333 = 114666.66666667
        ConversionResponse response = convert("BTC", "GBP", "2", "cmc");

        assertConversion(
                response,
                "BTC",
                "GBP",
                "2",
                "57333.33333333",
                "114666.66666666",
                RateStatus.FRESH,
                "cmc+mcc");
    }

    @Test
    void convert_shouldPreferCachedRateOverDatabase() {
        cacheFiat(createRate("mcc", "USD", "EUR", "1.20")); // database still has 1.17

        ConversionResponse response = convert("USD", "EUR", "100", "mcc");

        assertConversion(
                response,
                "USD",
                "EUR",
                "100",
                "1.2",
                "120.00000000",
                RateStatus.FRESH,
                "mcc");
    }

    @Test
    void convert_shouldMarkRateStale_whenOlderThanMaxAgeButNotExpired() {
        // fiat: max-age 5m, max-stale 1h
        Instant minus = Instant.now().minus(Duration.ofMinutes(10));
        cacheFiat(createRate("mcc", "USD", "EUR", "1.17", minus));

        ConversionResponse response = convert("USD", "EUR", "100", "mcc");

        assertConversion(
                response,
                "USD",
                "EUR",
                "100",
                "1.17",
                "117.00000000",
                RateStatus.STALE,
                "mcc");
    }

    @Test
    void batchConvert_shouldConvertFiatPairsInRequestOrder() {
        List<ConversionResponse> responses = ratesService.batchConvert(new BatchConversionRequest(List.of(
                new ConversionRequest("USD", "GBP", new BigDecimal("100")),
                new ConversionRequest("USD", "CZK", new BigDecimal("100")))), "mcc");

        assertThat(responses).hasSize(2);
        assertConversion(
                responses.get(0),
                "USD",
                "GBP",
                "100",
                "0.86",
                "86.00000000",
                RateStatus.FRESH,
                "mcc");
        assertConversion(
                responses.get(1),
                "USD",
                "CZK",
                "100",
                "20.84",
                "2084.00000000",
                RateStatus.FRESH,
                "mcc");
    }

    @Test
    void batchConvert_shouldResolveCryptoAndMixedPairsInRequestOrder() {
        List<ConversionResponse> responses = ratesService.batchConvert(new BatchConversionRequest(List.of(
                new ConversionRequest("BTC", "ETH", new BigDecimal("2")),
                new ConversionRequest("GBP", "BTC", new BigDecimal("100")),
                new ConversionRequest("BTC", "GBP", new BigDecimal("2")))), "cmc");

        assertThat(responses).hasSize(3);
        assertConversion(
                responses.get(0),
                "BTC",
                "ETH",
                "2",
                "28.66666667",
                "57.33333334",
                RateStatus.FRESH,
                "cmc");
        assertConversion(
                responses.get(1),
                "GBP",
                "BTC",
                "100",
                "0.00001744",
                "0.00174400",
                RateStatus.FRESH,
                "mcc+cmc");
        assertConversion(
                responses.get(2),
                "BTC",
                "GBP",
                "2",
                "57333.33333333",
                "114666.66666666",
                RateStatus.FRESH,
                "cmc+mcc");
    }


    private ConversionResponse convert(String from, String to, String amount, String provider) {
        return ratesService.convert(new ConversionRequest(from, to, new BigDecimal(amount)), provider);
    }

    private static void assertConversion(
            ConversionResponse response,
            String from,
            String to,
            String input,
            String rate,
            String output,
            RateStatus status,
            String provider) {
        assertThat(response.fromCurrency()).isEqualTo(from);
        assertThat(response.toCurrency()).isEqualTo(to);
        assertThat(response.inputAmount()).isEqualByComparingTo(input);
        assertThat(response.outputRate()).isEqualByComparingTo(rate);
        assertThat(response.outputAmount()).isEqualByComparingTo(output);
        assertThat(response.rateStatus()).isEqualTo(status);
        assertThat(response.provider()).isEqualTo(provider);
    }

}