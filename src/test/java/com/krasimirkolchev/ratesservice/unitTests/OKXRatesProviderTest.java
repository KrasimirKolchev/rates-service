package com.krasimirkolchev.ratesservice.unitTests;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krasimirkolchev.apicommon.dto.CryptoAsset;
import com.krasimirkolchev.apicommon.enums.RateStatus;
import com.krasimirkolchev.apicommon.loader.CryptoAssetLoader;
import com.krasimirkolchev.ratesservice.dto.CurrencyRate;
import com.krasimirkolchev.ratesservice.exception.RatesProviderUnavailableException;
import com.krasimirkolchev.ratesservice.providers.OKXRatesProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@SuppressWarnings({"rawtypes", "unchecked"})
class OKXRatesProviderTest {
    private static final String ENDPOINT = "https://example.com/tickers";
    private static final Instant TS = Instant.parse("2026-08-18T08:00:00Z");

    @Mock
    private RestClient restClient;
    @Mock
    private CryptoAssetLoader assetLoader;
    private OKXRatesProvider provider;

    @BeforeEach
    void setUp() {
        lenient().when(assetLoader.getAllCryptoAssets()).thenReturn(List.of(
                new CryptoAsset("BTC", "bitcoin"),
                new CryptoAsset("ETH", "ethereum")
        ));
        ObjectMapper objectMapper = new ObjectMapper()
                .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

        provider = new OKXRatesProvider(restClient, objectMapper, assetLoader);

        ReflectionTestUtils.setField(provider, "tickersEndpoint", ENDPOINT);
        ReflectionTestUtils.setField(provider, "defaultFiat", "USD");
        ReflectionTestUtils.setField(provider, "storageScale", 18);
    }

    @Test
    void fetchRates_shouldMapTickersToUsdBasedRates() {
        mockResponse(ok(ticker("BTC-USD", "\"50000\""), ticker("ETH-USD", "\"2500\"")));

        List<CurrencyRate> result = provider.fetchRates();

        assertThat(result).hasSize(2);
        assertThat(result).extracting(CurrencyRate::getBase).containsOnly("USD");
        assertThat(result).extracting(CurrencyRate::getProvider).containsOnly("okx");
        assertThat(result).extracting(CurrencyRate::getRateStatus).containsOnly(RateStatus.FRESH);
        assertThat(result).extracting(CurrencyRate::getTimestamp).containsOnly(TS);
        assertThat(rateOf(result, "BTC")).isEqualByComparingTo("0.00002");
        assertThat(rateOf(result, "ETH")).isEqualByComparingTo("0.0004");
    }

    @Test
    void fetchRates_shouldSkipAConfiguredSymbolMissingFromTheResponse() {
        mockResponse(ok(ticker("BTC-USD", "\"50000\"")));

        assertThat(provider.fetchRates()).extracting(CurrencyRate::getQuote).containsExactly("BTC");
    }

    @ParameterizedTest
    @CsvSource(value = {"null", "\"0\""}, nullValues = "NIL")
    void fetchRates_shouldSkipTickersWithoutAPositiveIndexPrice(String idxPx) {
        mockResponse(ok(ticker("BTC-USD", "\"50000\""), ticker("ETH-USD", idxPx)));

        assertThat(provider.fetchRates()).extracting(CurrencyRate::getQuote).containsExactly("BTC");
    }

    @Test
    void fetchRates_shouldReturnAnEmptyList_whenNoConfiguredSymbolIsPresent() {
        mockResponse(ok(ticker("DOGE-USD", "\"0.1\"")));

        assertThat(provider.fetchRates()).isEmpty();
    }

    @Test
    void fetchRates_shouldIgnoreCaseAndWhitespaceOfConfiguredSymbols() {
        mockResponse(ok(ticker("BTC-USD", "\"50000\""), ticker("ETH-USD", "\"2500\"")));

        assertThat(provider.fetchRates()).extracting(CurrencyRate::getQuote)
                .containsExactlyInAnyOrder("BTC", "ETH");
    }

    @ParameterizedTest
    @CsvSource({"18,0.333333333333333333", "8,0.33333333", "4,0.3333"})
    void fetchRates_shouldInvertThePriceAtTheConfiguredStorageScale(int scale, String expected) {
        ReflectionTestUtils.setField(provider, "storageScale", scale);
        mockResponse(ok(ticker("BTC-USD", "\"3\"")));

        BigDecimal rate = provider.fetchRates().get(0).getRate();

        assertThat(rate).isEqualByComparingTo(expected);
        assertThat(rate.scale()).isEqualTo(scale);
    }

    @Test
    void fetchRates_shouldRequestTheConfiguredQuoteCurrencyAndAcceptJson() {
        RestClient.RequestHeadersUriSpec request = mockResponse(ok(ticker("BTC-USD", "\"50000\"")));

        provider.fetchRates();

        ArgumentCaptor<String> uri = ArgumentCaptor.forClass(String.class);
        verify(request).uri(uri.capture());
        assertThat(uri.getValue()).startsWith(ENDPOINT + "?");
        MultiValueMap<String, String> params = UriComponentsBuilder.fromUriString(uri.getValue())
                .build().getQueryParams();
        assertThat(params.get("quoteCcy")).containsExactly("USD");
        verify(request).header("Accept", "application/json");
    }

    @Test
    void fetchRates_shouldThrow_whenOkxReturnsAnErrorCode() {
        mockResponse("{\"code\":\"51001\",\"msg\":\"Instrument ID does not exist\",\"data\":[]}");

        assertThatThrownBy(() -> provider.fetchRates())
                .isInstanceOf(RatesProviderUnavailableException.class)
                .hasMessage("OKX returned error: 51001 - Instrument ID does not exist");
    }

    @Test
    void fetchRates_shouldThrow_whenThereIsNoMarketData() {
        mockResponse("{\"code\":\"0\",\"msg\":\"\",\"data\":[]}");

        assertThatThrownBy(() -> provider.fetchRates())
                .isInstanceOf(RatesProviderUnavailableException.class)
                .hasMessage("OKX returned no market data");
    }

    @Test
    void fetchRates_shouldThrow_whenTheBodyIsNull() {
        mockResponse("null");

        assertThatThrownBy(() -> provider.fetchRates())
                .isInstanceOf(RatesProviderUnavailableException.class)
                .hasMessage("Empty response from OKX");
    }

    @Test
    void fetchRates_shouldWrapParsingErrors() {
        mockResponse("this is not json");

        assertThatThrownBy(() -> provider.fetchRates())
                .isInstanceOf(RatesProviderUnavailableException.class)
                .hasMessage("Failed to parse OKX response")
                .hasCauseInstanceOf(Exception.class);
    }

    @Test
    void fallback_shouldThrowProviderUnavailableExceptionWithOriginalCause() {
        RuntimeException cause = new RuntimeException("Connection failed");

        assertThatThrownBy(() -> provider.fallback(cause))
                .isInstanceOf(RatesProviderUnavailableException.class)
                .hasMessage("OKX provider unavailable")
                .hasCause(cause);
    }

    private RestClient.RequestHeadersUriSpec mockResponse(String body) {
        RestClient.RequestHeadersUriSpec request = mock(RestClient.RequestHeadersUriSpec.class);
        RestClient.ResponseSpec responseSpec = mock(RestClient.ResponseSpec.class);

        when(restClient.get()).thenReturn(request);
        when(request.uri(anyString())).thenReturn(request);
        when(request.header(anyString(), anyString())).thenReturn(request);
        when(request.retrieve()).thenReturn(responseSpec);
        when(responseSpec.body(String.class)).thenReturn(body);
        return request;
    }

    private static BigDecimal rateOf(List<CurrencyRate> rates, String symbol) {
        return rates.stream().filter(r -> r.getQuote().equals(symbol)).findFirst().orElseThrow().getRate();
    }

    private static String ticker(String instId, String idxPx) {
        return "{\"instId\":\"%s\",\"idxPx\":%s,\"ts\":\"%d\"}".formatted(instId, idxPx, TS.toEpochMilli());
    }

    private static String ok(String... tickers) {
        return "{\"code\":\"0\",\"msg\":\"\",\"data\":[" + String.join(",", tickers) + "]}";
    }
}