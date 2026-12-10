package com.krasimirkolchev.ratesservice.unitTests;

import com.krasimirkolchev.apicommon.dto.BatchConversionRequest;
import com.krasimirkolchev.apicommon.dto.ConversionRequest;
import com.krasimirkolchev.apicommon.dto.ConversionResponse;
import com.krasimirkolchev.apicommon.dto.CryptoAsset;
import com.krasimirkolchev.apicommon.enums.RateStatus;
import com.krasimirkolchev.apicommon.loader.CryptoAssetLoader;
import com.krasimirkolchev.ratesservice.cache.RatesCache;
import com.krasimirkolchev.ratesservice.dto.CurrencyRate;
import com.krasimirkolchev.ratesservice.enums.RateType;
import com.krasimirkolchev.ratesservice.exception.InvalidProviderException;
import com.krasimirkolchev.ratesservice.exception.RateNotFoundException;
import com.krasimirkolchev.ratesservice.persistence.CryptoRatesPersistence;
import com.krasimirkolchev.ratesservice.persistence.FiatRatesPersistence;
import com.krasimirkolchev.ratesservice.providers.RatesRouting;
import com.krasimirkolchev.ratesservice.service.ConversionService;
import com.krasimirkolchev.ratesservice.service.RatesQueryServiceImpl;
import com.krasimirkolchev.ratesservice.utils.RatesFreshnessPolicy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static com.krasimirkolchev.ratesservice.RatesTestsCommon.createRate;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class RatesQueryServiceImplTest {
    @Mock
    private FiatRatesPersistence fiatRatesPersistence;
    @Mock
    private CryptoRatesPersistence cryptoRatesPersistence;
    @Mock
    private RatesCache ratesCache;
    @Mock
    private ConversionService conversionService;
    @Mock
    private CryptoAssetLoader assetLoader;
    private CurrencyRate cross;
    private RatesQueryServiceImpl service;

    @BeforeEach
    void setUp() {
        lenient().when(assetLoader.getAllCryptoAssets()).thenReturn(List.of(
                new CryptoAsset("BTC", "bitcoin"),
                new CryptoAsset("ETH", "ethereum")));

        RatesRouting routing = new RatesRouting(
                assetLoader, "USD,EUR,GBP,CZK", List.of("cmc", "okx"), "mcc");

        RatesFreshnessPolicy freshnessPolicy = new RatesFreshnessPolicy(
                Duration.ofSeconds(120),
                Duration.ofMinutes(10),
                Duration.ofMinutes(5),
                Duration.ofHours(1));

        service = new RatesQueryServiceImpl(fiatRatesPersistence, cryptoRatesPersistence, ratesCache,
                conversionService, freshnessPolicy, routing);

        cross = createRate("mcc", "EUR", "GBP", "0.888888888888888889");
    }

    @Test
    void getRate_shouldReturnOne_whenBothCurrenciesAreTheSame() {
        CurrencyRate result = service.getRate("btc", "BTC", null);

        assertThat(result.getRate()).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(result.getRateStatus()).isEqualTo(RateStatus.FRESH);
        assertThat(result.getProvider()).isEqualTo("identity");
        verifyNoInteractions(ratesCache, fiatRatesPersistence, cryptoRatesPersistence, conversionService);
    }

    @Test
    void getRate_shouldThrow_whenACurrencyIsNotSupported() {
        assertThatThrownBy(() -> service.getRate("EUR", "XYZ", null))
                .isInstanceOf(RateNotFoundException.class)
                .hasMessageContaining("XYZ");

        verifyNoInteractions(ratesCache, fiatRatesPersistence, cryptoRatesPersistence, conversionService);
    }

    @ParameterizedTest
    @CsvSource({"BTC,ETH,binance", "BTC,ETH,mcc", "EUR,GBP,cmc", "EUR,GBP,okx"})
    void getRate_shouldRejectAProviderThatDoesNotServeThePair(String base, String quote, String provider) {
        assertThatThrownBy(() -> service.getRate(base, quote, provider))
                .isInstanceOf(InvalidProviderException.class);

        verifyNoInteractions(ratesCache, fiatRatesPersistence, cryptoRatesPersistence, conversionService);
    }

    @Test
    void getRate_shouldNormalizeCurrenciesAndProvider() {
        CurrencyRate eur = usd("mcc", "EUR", "0.90");
        CurrencyRate gbp = usd("mcc", "GBP", "0.80");
        cached(eur);
        cached(gbp);
        when(conversionService.crossRate(eur, gbp, "EUR", "GBP")).thenReturn(cross);

        assertThat(service.getRate(" eur ", "gbp", " MCC ")).isSameAs(cross);
    }

    @Test
    void getRate_shouldCrossTwoFiatLegsFromMcc() {
        CurrencyRate eur = usd("mcc", "EUR", "0.90");
        CurrencyRate gbp = usd("mcc", "GBP", "0.80");
        cached(eur);
        cached(gbp);
        when(conversionService.crossRate(eur, gbp, "EUR", "GBP")).thenReturn(cross);

        assertThat(service.getRate("EUR", "GBP", null)).isSameAs(cross);

        verifyNoInteractions(fiatRatesPersistence, cryptoRatesPersistence);
    }

    @Test
    void getRate_shouldUseAnIdentityLegForUsd() {
        CurrencyRate eur = usd("mcc", "EUR", "0.90");
        cached(eur);
        when(conversionService.crossRate(any(), eq(eur), eq("USD"), eq("EUR"))).thenReturn(cross);

        service.getRate("USD", "EUR", "mcc");

        ArgumentCaptor<CurrencyRate> baseLeg = ArgumentCaptor.forClass(CurrencyRate.class);
        verify(conversionService).crossRate(baseLeg.capture(), eq(eur), eq("USD"), eq("EUR"));
        assertThat(baseLeg.getValue().getRate()).isEqualByComparingTo(BigDecimal.ONE);
        verify(ratesCache, never()).get(anyString(), eq("USD"), eq("USD"));
    }

    @Test
    void getRate_shouldFallBackToTheDatabase_whenTheCacheMisses() {
        CurrencyRate eur = usd("mcc", "EUR", "0.90");
        CurrencyRate gbp = usd("mcc", "GBP", "0.80");
        when(fiatRatesPersistence.findActive("mcc", "USD", "EUR")).thenReturn(Optional.of(eur));
        when(fiatRatesPersistence.findActive("mcc", "USD", "GBP")).thenReturn(Optional.of(gbp));
        when(conversionService.crossRate(eur, gbp, "EUR", "GBP")).thenReturn(cross);

        assertThat(service.getRate("EUR", "GBP", "mcc")).isSameAs(cross);

        verify(ratesCache).get("mcc", "USD", "EUR");
        verify(ratesCache).get("mcc", "USD", "GBP");
        verifyNoInteractions(cryptoRatesPersistence);
    }

    @Test
    void getRate_shouldThrow_whenAFiatLegIsMissingEverywhere() {
        cached(usd("mcc", "EUR", "0.90")); // CZK is supported but has no rate

        assertThatThrownBy(() -> service.getRate("EUR", "CZK", null))
                .isInstanceOf(RateNotFoundException.class)
                .hasMessageContaining("CZK");

        verifyNoInteractions(conversionService);
    }

    @Test
    void getRate_shouldUseTheRequestedCryptoProviderForBothLegs() {
        CurrencyRate btc = usd("okx", "BTC", "0.00002");
        CurrencyRate eth = usd("okx", "ETH", "0.0004");
        when(cryptoRatesPersistence.findActive("okx", "USD", "BTC")).thenReturn(Optional.of(btc));
        when(cryptoRatesPersistence.findActive("okx", "USD", "ETH")).thenReturn(Optional.of(eth));
        when(conversionService.crossRate(btc, eth, "BTC", "ETH")).thenReturn(cross);

        assertThat(service.getRate("BTC", "ETH", "okx")).isSameAs(cross);

        verify(ratesCache, never()).get(eq("cmc"), anyString(), anyString());
        verifyNoInteractions(fiatRatesPersistence);
    }

    @Test
    void getRate_shouldPreferCmc_whenNoProviderIsRequested() {
        CurrencyRate btc = usd("cmc", "BTC", "0.000015");
        CurrencyRate eth = usd("cmc", "ETH", "0.00043");
        cached(btc);
        cached(eth);
        when(conversionService.crossRate(btc, eth, "BTC", "ETH")).thenReturn(cross);

        assertThat(service.getRate("BTC", "ETH", null)).isSameAs(cross);

        verify(ratesCache, never()).get(eq("okx"), anyString(), anyString());
    }

    @Test
    void getRate_shouldFallBackToOkx_whenCmcRateIsExpired() {
        CurrencyRate cmcBtc = usd("cmc", "BTC", "0.000015", Duration.ofMinutes(15)); // crypto max-stale is 10m
        CurrencyRate okxBtc = usd("okx", "BTC", "0.00002");
        CurrencyRate okxEth = usd("okx", "ETH", "0.0004");
        cached(cmcBtc);
        cached(okxBtc);
        cached(okxEth);
        when(conversionService.crossRate(okxBtc, okxEth, "BTC", "ETH")).thenReturn(cross);

        assertThat(service.getRate("BTC", "ETH", null)).isSameAs(cross);
    }

    @Test
    void getRate_shouldNotFallBack_whenTheProviderIsExplicit() {
        cached(usd("cmc", "BTC", "0.000015")); // no cmc ETH

        assertThatThrownBy(() -> service.getRate("BTC", "ETH", "cmc"))
                .isInstanceOf(RateNotFoundException.class)
                .hasMessageContaining("ETH");

        verify(ratesCache, never()).get(eq("okx"), anyString(), anyString());
        verifyNoInteractions(conversionService);
    }

    @Test
    void getRate_shouldThrow_whenNoProviderCanPriceThePair() {
        assertThatThrownBy(() -> service.getRate("BTC", "ETH", null))
                .isInstanceOf(RateNotFoundException.class);

        verifyNoInteractions(conversionService);
    }

    @Test
    void getRate_shouldUseMccForTheFiatLegAndTheCryptoProviderForTheCryptoLeg() {
        CurrencyRate gbp = usd("mcc", "GBP", "0.80");
        CurrencyRate btc = usd("cmc", "BTC", "0.000015");
        when(fiatRatesPersistence.findActive("mcc", "USD", "GBP")).thenReturn(Optional.of(gbp));
        when(cryptoRatesPersistence.findActive("cmc", "USD", "BTC")).thenReturn(Optional.of(btc));
        when(conversionService.crossRate(gbp, btc, "GBP", "BTC")).thenReturn(cross);

        assertThat(service.getRate("GBP", "BTC", "cmc")).isSameAs(cross);

        verify(ratesCache).get("mcc", "USD", "GBP");
        verify(ratesCache).get("cmc", "USD", "BTC");
        verify(fiatRatesPersistence, never()).findActive(eq("cmc"), anyString(), anyString());
        verify(cryptoRatesPersistence, never()).findActive(eq("mcc"), anyString(), anyString());
    }

    @Test
    void getRate_shouldMarkAFiatLegStale_whenOlderThanTheFiatMaxAge() {
        CurrencyRate eur = usd("mcc", "EUR", "0.90", Duration.ofMinutes(10)); // fiat max-age 5m
        cached(eur);
        when(conversionService.crossRate(any(), eq(eur), anyString(), anyString())).thenReturn(cross);

        service.getRate("USD", "EUR", "mcc");

        assertThat(eur.getRateStatus()).isEqualTo(RateStatus.STALE);
    }

    @Test
    void getRate_shouldApplyDifferentThresholdsToFiatAndCrypto() {
        CurrencyRate fiat = usd("mcc", "EUR", "0.90", Duration.ofMinutes(4));    // fiat max-age 5m  -> fresh
        CurrencyRate crypto = usd("cmc", "BTC", "0.000015", Duration.ofMinutes(4)); // crypto max-age 2m -> stale
        cached(fiat);
        cached(crypto);
        when(conversionService.crossRate(any(), any(), anyString(), anyString())).thenReturn(cross);

        service.getRate("USD", "EUR", "mcc");
        service.getRate("USD", "BTC", "cmc");

        assertThat(fiat.getRateStatus()).isEqualTo(RateStatus.FRESH);
        assertThat(crypto.getRateStatus()).isEqualTo(RateStatus.STALE);
    }

    @Test
    void getRate_shouldThrow_whenAFiatLegIsExpired() {
        cached(usd("mcc", "EUR", "0.90", Duration.ofHours(2))); // fiat max-stale 1h

        assertThatThrownBy(() -> service.getRate("USD", "EUR", "mcc"))
                .isInstanceOf(RateNotFoundException.class)
                .hasMessageContaining("expired");

        verifyNoInteractions(conversionService);
    }

    @Test
    void batchConvert_shouldConvertEveryRequestInOrder() {
        CurrencyRate eur = usd("mcc", "EUR", "0.90");
        CurrencyRate gbp = usd("mcc", "GBP", "0.80");
        cached(eur);
        cached(gbp);
        CurrencyRate eurGbp = createRate("mcc", "EUR", "GBP", "0.888888888888888889");
        CurrencyRate gbpEur = createRate("mcc", "GBP", "EUR", "1.125");
        when(conversionService.crossRate(eur, gbp, "EUR", "GBP")).thenReturn(eurGbp);
        when(conversionService.crossRate(gbp, eur, "GBP", "EUR")).thenReturn(gbpEur);

        ConversionRequest first = new ConversionRequest("EUR", "GBP", new BigDecimal("10"));
        ConversionRequest second = new ConversionRequest("GBP", "EUR", new BigDecimal("20"));
        ConversionResponse firstResponse = response("EUR", "GBP", "10");
        ConversionResponse secondResponse = response("GBP", "EUR", "20");
        when(conversionService.convert(eurGbp, first.amount())).thenReturn(firstResponse);
        when(conversionService.convert(gbpEur, second.amount())).thenReturn(secondResponse);

        List<ConversionResponse> result = service.batchConvert(
                new BatchConversionRequest(List.of(first, second)), "mcc");

        assertThat(result).containsExactly(firstResponse, secondResponse);
    }

    @Test
    void batchConvert_shouldResolveEachDistinctPairOnce() {
        CurrencyRate eur = usd("mcc", "EUR", "0.90");
        CurrencyRate gbp = usd("mcc", "GBP", "0.80");
        cached(eur);
        cached(gbp);
        when(conversionService.crossRate(eur, gbp, "EUR", "GBP")).thenReturn(cross);
        when(conversionService.convert(eq(cross), any(BigDecimal.class)))
                .thenReturn(response("EUR", "GBP", "10"));

        service.batchConvert(new BatchConversionRequest(List.of(
                new ConversionRequest("EUR", "GBP", new BigDecimal("10")),
                new ConversionRequest("eur", "gbp", new BigDecimal("20")),
                new ConversionRequest("EUR", "GBP", new BigDecimal("30")))), "mcc");

        verify(ratesCache, times(1)).get("mcc", "USD", "EUR");
        verify(conversionService, times(1)).crossRate(eur, gbp, "EUR", "GBP");
        verify(conversionService, times(3)).convert(eq(cross), any(BigDecimal.class));
    }

    @Test
    void batchConvert_shouldFailTheWholeBatch_whenOnePairCannotBePriced() {
        CurrencyRate eur = usd("mcc", "EUR", "0.90");
        CurrencyRate gbp = usd("mcc", "GBP", "0.80");
        cached(eur);
        cached(gbp);
        when(conversionService.crossRate(eur, gbp, "EUR", "GBP")).thenReturn(cross);
        when(conversionService.convert(eq(cross), any(BigDecimal.class)))
                .thenReturn(response("EUR", "GBP", "10"));

        BatchConversionRequest requests = new BatchConversionRequest(List.of(
                new ConversionRequest("EUR", "GBP", new BigDecimal("10")),
                new ConversionRequest("EUR", "XYZ", new BigDecimal("10"))));

        assertThatThrownBy(() -> service.batchConvert(requests, "mcc"))
                .isInstanceOf(RateNotFoundException.class)
                .hasMessageContaining("XYZ");
    }

    @Test
    void getAllRates_shouldReturnWhatTheCacheHolds() {
        Map<RateType, Map<String, List<CurrencyRate>>> all = Map.of(
                RateType.FIAT, Map.of("mcc", List.of(usd("mcc", "EUR", "0.90"))),
                RateType.CRYPTO, Map.of("cmc", List.of(
                        createRate("cmc", "BTC", "USD", "0.0000005", Instant.now()))));
        when(ratesCache.getAllRates()).thenReturn(all);

        assertThat(service.getAllRates()).isSameAs(all);

        verify(ratesCache).getAllRates();
    }

    private static CurrencyRate usd(String provider, String quote, String rate) {
        return createRate(provider, "USD", quote, rate);
    }

    private static CurrencyRate usd(String provider, String quote, String rate, Duration age) {
        return createRate(provider, "USD", quote, rate, Instant.now().minus(age));
    }

    private void cached(CurrencyRate rate) {
        when(ratesCache.get(rate.getProvider(), "USD", rate.getQuote())).thenReturn(Optional.of(rate));
    }

    private static ConversionResponse response(String from, String to, String amount) {
        return new ConversionResponse(from, to, new BigDecimal(amount), BigDecimal.ONE,
                new BigDecimal(amount), RateStatus.FRESH, Instant.now(), "mcc");
    }
}