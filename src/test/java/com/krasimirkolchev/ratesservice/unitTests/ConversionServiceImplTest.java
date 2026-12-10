package com.krasimirkolchev.ratesservice.unitTests;

import com.krasimirkolchev.apicommon.dto.ConversionResponse;
import com.krasimirkolchev.apicommon.enums.RateStatus;
import com.krasimirkolchev.ratesservice.dto.CurrencyRate;
import com.krasimirkolchev.ratesservice.exception.RateNotFoundException;
import com.krasimirkolchev.ratesservice.service.ConversionServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Instant;

import static com.krasimirkolchev.ratesservice.RatesTestsCommon.createRate;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ConversionServiceImplTest {
    private static final int CONVERSION_SCALE = 8;
    private static final int STORAGE_SCALE = 18;
    private ConversionServiceImpl conversionService;

    @BeforeEach
    void setUp() {
        conversionService = withScales(CONVERSION_SCALE, STORAGE_SCALE);
    }

    private static ConversionServiceImpl withScales(int conversionScale, int storageScale) {
        ConversionServiceImpl service = new ConversionServiceImpl();
        ReflectionTestUtils.setField(service, "conversionScale", conversionScale);
        ReflectionTestUtils.setField(service, "storageScale", storageScale);
        return service;
    }


    @Test
    void convert_shouldMultiplyTheAmountByTheRate() {
        ConversionResponse response = conversionService.convert(
                createRate("mcc", "EUR", "USD", "1.10"),
                new BigDecimal("10"));

        assertThat(response.outputAmount()).isEqualByComparingTo("11.00000000");
    }

    @Test
    void convert_shouldKeepTheRateUntouched_forAnAmountOfOne() {
        ConversionResponse response = conversionService.convert(
                createRate("mcc", "EUR", "USD", "1.10000000"),
                BigDecimal.ONE);

        assertThat(response.outputRate()).isEqualByComparingTo("1.10");
        assertThat(response.outputAmount()).isEqualByComparingTo("1.10000000");
    }

    @Test
    void convert_shouldHandleAFractionalAmount() {
        ConversionResponse response = conversionService.convert(
                createRate("cmc", "BTC", "EUR", "60000.12345678"),
                new BigDecimal("0.001"));

        assertThat(response.outputAmount()).isEqualByComparingTo("60.00012346");
    }

    @ParameterizedTest
    @CsvSource({
            "0.123456785,0.12345679", // exactly half -> up
            "0.123456784,0.12345678", // below half -> down
            "0.123456775,0.12345678"  // exactly half -> up
    })
    void convert_shouldRoundTheAmountHalfUpAtTheConversionScale(String rate, String expected) {
        ConversionResponse response = conversionService.convert(
                createRate("mcc", "EUR", "USD", rate)
                , BigDecimal.ONE);

        assertThat(response.outputAmount()).isEqualByComparingTo(expected);
        assertThat(response.outputAmount().scale()).isEqualTo(CONVERSION_SCALE);
    }

    @Test
    void convert_shouldRoundOnlyOnce_whenTheRateIsStoredAtHighPrecision() {
        // 28.666666666666666667 x 2 = 57.333333333333333334 -> 57.33333333
        // (rounding the rate to 8 digits first would have given 57.33333334)
        ConversionResponse response = conversionService.convert(
                createRate("cmc", "BTC", "ETH", "28.666666666666666667"),
                new BigDecimal("2"));

        assertThat(response.outputAmount()).isEqualByComparingTo("57.33333333");
    }

    @Test
    void convert_shouldPopulateTheResponse() {
        ConversionResponse response = conversionService.convert(
                createRate("cmc", "BTC", "EUR", "60000"),
                new BigDecimal("10"));

        assertThat(response.fromCurrency()).isEqualTo("BTC");
        assertThat(response.toCurrency()).isEqualTo("EUR");
        assertThat(response.inputAmount()).isEqualByComparingTo("10");
        assertThat(response.outputRate()).isEqualByComparingTo("60000");
        assertThat(response.outputAmount()).isEqualByComparingTo("600000");
        assertThat(response.rateStatus()).isEqualTo(RateStatus.FRESH);
        assertThat(response.provider()).isEqualTo("cmc");
        assertThat(response.timestamp()).isNotNull();
    }

    @Test
    void convert_shouldPassTheRateStatusThrough() {
        CurrencyRate rate = createRate("mcc", "EUR", "USD", "1.10");
        rate.setRateStatus(RateStatus.STALE);

        assertThat(conversionService.convert(rate, BigDecimal.TEN).rateStatus()).isEqualTo(RateStatus.STALE);
    }

    @Test
    void crossRate_shouldDivideTheQuoteLegByTheBaseLeg() {
        // USD/EUR 0.90909090 and USD/GBP 0.80 -> EUR/GBP
        CurrencyRate result = conversionService.crossRate(
                createRate("mcc", "USD", "EUR", "0.90909090"),
                createRate("mcc", "USD", "GBP", "0.80"),
                "EUR", "GBP");

        assertThat(result.getBase()).isEqualTo("EUR");
        assertThat(result.getQuote()).isEqualTo("GBP");
        assertThat(result.getRate()).isEqualByComparingTo("0.88000001");
    }

    @Test
    void crossRate_shouldCalculateCryptoToFiat() {
        CurrencyRate result = conversionService.crossRate(
                createRate("cmc", "USD", "BTC", "0.00001666666667"),
                createRate("mcc", "USD", "EUR", "0.90909091"),
                "BTC", "EUR");

        assertThat(result.getBase()).isEqualTo("BTC");
        assertThat(result.getQuote()).isEqualTo("EUR");
        assertThat(result.getRate()).isEqualByComparingTo("54545.45458909");
    }

    @Test
    void crossRate_shouldUseTheConfiguredStorageScale() {
        CurrencyRate result = withScales(CONVERSION_SCALE, 4).crossRate(
                createRate("mcc", "USD", "EUR", "0.90"),
                createRate("mcc", "USD", "GBP", "0.80"),
                "EUR", "GBP");

        assertThat(result.getRate()).isEqualByComparingTo("0.88888889");
        assertThat(result.getRate().scale()).isEqualTo(8);
    }

    @ParameterizedTest
    @CsvSource({
            "0.3,0.2,0.66666667", // ...6666 -> rounds up
            "0.3,0.1,0.33333333"  // ...3333 -> rounds down
    })
    void crossRate_shouldRoundHalfUp(String baseRate, String quoteRate, String expected) {
        CurrencyRate result = conversionService.crossRate(
                createRate("mcc", "USD", "EUR", baseRate),
                createRate("mcc", "USD", "GBP", quoteRate),
                "EUR", "GBP");

        assertThat(result.getRate()).isEqualByComparingTo(expected);
    }

    @Test
    void crossRate_shouldReportTheOlderTimestampOfTheTwoRates() {
        Instant older = Instant.parse("2026-08-18T07:00:00Z");
        Instant newer = Instant.parse("2026-08-18T07:05:00Z");

        CurrencyRate baseIsNewer = conversionService.crossRate(
                createRate("mcc", "USD", "EUR", "0.90", newer),
                createRate("mcc", "USD", "GBP", "0.80", older), "EUR", "GBP");
        CurrencyRate baseIsOlder = conversionService.crossRate(
                createRate("mcc", "USD", "EUR", "0.90", older),
                createRate("mcc", "USD", "GBP", "0.80", newer), "EUR", "GBP");

        assertThat(baseIsNewer.getTimestamp()).isEqualTo(older);
        assertThat(baseIsOlder.getTimestamp()).isEqualTo(older);
    }

    @ParameterizedTest
    @CsvSource({"FRESH,FRESH,FRESH", "STALE,FRESH,STALE", "FRESH,STALE,STALE", "STALE,STALE,STALE"})
    void crossRate_shouldBeStale_whenEitherRateIsStale(RateStatus base, RateStatus quote, RateStatus expected) {
        CurrencyRate baseUsd = createRate("mcc", "USD", "EUR", "0.90");
        CurrencyRate quoteUsd = createRate("mcc", "USD", "GBP", "0.80");
        baseUsd.setRateStatus(base);
        quoteUsd.setRateStatus(quote);

        assertThat(conversionService.crossRate(baseUsd, quoteUsd, "EUR", "GBP").getRateStatus())
                .isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource({"mcc,mcc,mcc", "cmc,mcc,cmc+mcc", "mcc,cmc,mcc+cmc"})
    void crossRate_shouldNameTheDistinctProvidersOfTheRate(String baseProvider, String quoteProvider, String expected) {
        CurrencyRate result = conversionService.crossRate(
                createRate(baseProvider, "USD", "EUR", "0.90"),
                createRate(quoteProvider, "USD", "GBP", "0.80"), "EUR", "GBP");

        assertThat(result.getProvider()).isEqualTo(expected);
    }

    @Test
    void crossRate_shouldIgnoreRateWithoutProvider() {
        // the USD identity leg built by the query service has no provider
        CurrencyRate usdLeg = createRate(null, "USD", "USD", "1");

        CurrencyRate result = conversionService.crossRate(
                usdLeg, createRate("mcc", "USD", "GBP", "0.80"), "USD", "GBP");

        assertThat(result.getProvider()).isEqualTo("mcc");
    }

    @Test // needs: reject non-positive legs in crossRate (see the review)
    void crossRate_shouldThrowRateNotFound_whenRateIsZero() {
        assertThatThrownBy(() -> conversionService.crossRate(
                createRate("mcc", "USD", "EUR", "0"),
                createRate("mcc", "USD", "GBP", "0.80"), "EUR", "GBP"))
                .isInstanceOf(RateNotFoundException.class);
    }
}