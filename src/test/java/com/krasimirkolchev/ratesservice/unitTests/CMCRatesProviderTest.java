package com.krasimirkolchev.ratesservice.unitTests;

import com.krasimirkolchev.apicommon.dto.CryptoAsset;
import com.krasimirkolchev.apicommon.enums.RateStatus;
import com.krasimirkolchev.apicommon.loader.CryptoAssetLoader;
import com.krasimirkolchev.ratesservice.dto.CurrencyRate;
import com.krasimirkolchev.ratesservice.exception.RatesProviderUnavailableException;
import com.krasimirkolchev.ratesservice.providers.CMCRatesProvider;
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
class CMCRatesProviderTest {
    private static final String QUOTE_ENDPOINT = "https://example.com/quote";
    private static final String API_KEY = "test-api-key";
    private static final Instant TS = Instant.parse("2026-08-13T07:00:00Z");

    @Mock
    private RestClient restClient;
    private CMCRatesProvider provider;
    @Mock
    private CryptoAssetLoader assetLoader;

    @BeforeEach
    void setUp() {
        lenient().when(assetLoader.getAllCryptoAssets()).thenReturn(List.of(
                new CryptoAsset("BTC", "bitcoin"),
                new CryptoAsset("ETH", "ethereum")));

        provider = new CMCRatesProvider(restClient, assetLoader);

        ReflectionTestUtils.setField(provider, "mapEndpoint", "https://example.com/map");
        ReflectionTestUtils.setField(provider, "quoteEndpoint", QUOTE_ENDPOINT);
        ReflectionTestUtils.setField(provider, "apiKey", API_KEY);
        ReflectionTestUtils.setField(provider, "defaultFiat", "USD");
        ReflectionTestUtils.setField(provider, "storageScale", 18);
    }

    @Test
    void fetchRates_shouldMapActiveConfiguredRatesToUsdBasedRates() {
        mockResponse(response(
                "0",
                rate("BTC", "bitcoin", "1", 100000.0),
                rate("ETH", "ethereum", "1", 5000.0)));

        List<CurrencyRate> result = provider.fetchRates();

        assertThat(result).hasSize(2);
        assertThat(result).extracting(CurrencyRate::getBase).containsOnly("USD");
        assertThat(result).extracting(CurrencyRate::getProvider).containsOnly("cmc");
        assertThat(result).extracting(CurrencyRate::getRateStatus).containsOnly(RateStatus.FRESH);
        assertThat(result).extracting(CurrencyRate::getTimestamp).containsOnly(TS);
        assertThat(rateOf(result, "BTC")).isEqualByComparingTo("0.00001");
        assertThat(rateOf(result, "ETH")).isEqualByComparingTo("0.0002");
    }

    @Test
    void fetchRates_shouldIgnoreInactiveRates() {
        mockResponse(response(
                "0",
                rate("BTC", "bitcoin", "1", 100000.0),
                rate("ETH", "ethereum", "0", 5000.0)));

        assertThat(provider.fetchRates()).extracting(CurrencyRate::getQuote).containsExactly("BTC");
    }

    @Test
    void fetchRates_shouldIgnoreRatesWithoutActiveFlag() {
        mockResponse(response(
                "0",
                rate("BTC", "bitcoin", "1", 100000.0),
                rate("ETH", "ethereum", "null", 5000.0)));

        assertThat(provider.fetchRates()).extracting(CurrencyRate::getQuote).containsExactly("BTC");
    }

    @Test
    void fetchRates_shouldIgnoreSymbolsThatAreNotConfigured() {
        mockResponse(response(
                "0",
                rate("BTC", "bitcoin", "1", 100000.0),
                rate("DOGE", "doge", "1", 0.1)));

        assertThat(provider.fetchRates()).extracting(CurrencyRate::getQuote).containsExactly("BTC");
    }

    @Test
    void fetchRates_shouldSkipRatesWithoutAPositivePrice() {
        mockResponse(response(
                "0",
                rate("BTC","bitcoin",  "1", 100000.0),
                rate("ETH","ethereum", "1", 0.0)));

        assertThat(provider.fetchRates()).extracting(CurrencyRate::getQuote).containsExactly("BTC");
    }

    @ParameterizedTest
    @CsvSource({"18,0.333333333333333333", "8,0.33333333", "4,0.3333"})
    void fetchRates_shouldInvertThePriceAtTheConfiguredStorageScale(int scale, String expected) {
        ReflectionTestUtils.setField(provider, "storageScale", scale);
        mockResponse(response("0", rate("BTC", "bitcoin", "1", 3.0)));

        BigDecimal rate = provider.fetchRates().get(0).getRate();

        assertThat(rate).isEqualByComparingTo(expected);
        assertThat(rate.scale()).isEqualTo(scale);
    }

    @Test
    void fetchRates_shouldRequestConfiguredSlugsAndFiat() {
        RestClient.RequestHeadersUriSpec request = mockResponse(response(
                "0",
                rate("BTC", "bitcoin", "1", 3.0)));

        provider.fetchRates();

        MultiValueMap<String, String> params = queryOf(request);
        assertThat(params.get("slug")).containsExactly("bitcoin,ethereum");
        assertThat(params).doesNotContainKey("symbol");
    }

    @Test
    void fetchRates_shouldSendApiKeyAndAcceptHeaders() {
        RestClient.RequestHeadersUriSpec request = mockResponse(response(
                "0",
                rate("BTC", "bitcoin", "1", 3.0)));

        provider.fetchRates();

        verify(request).header("Accept", "application/json");
        verify(request).header("X-CMC_PRO_API_KEY", API_KEY);
    }

    @Test
    void fetchRates_shouldThrow_whenCoinMarketCapReturnsAnErrorCode() {
        mockResponse(response("1001"));

        assertThatThrownBy(() -> provider.fetchRates())
                .isInstanceOf(RatesProviderUnavailableException.class)
                .hasMessage("CoinMarketCap returned error: 1001");
    }

    @Test
    void fetchRates_shouldThrow_whenThereIsNoData() {
        mockResponse(response("0"));

        assertThatThrownBy(() -> provider.fetchRates())
                .isInstanceOf(RatesProviderUnavailableException.class)
                .hasMessage("CoinMarketCap returned no crypto data");
    }

    @Test
    void fetchRates_shouldThrow_whenTheBodyIsNull() {
        mockResponse("null");

        assertThatThrownBy(() -> provider.fetchRates())
                .isInstanceOf(RatesProviderUnavailableException.class)
                .hasMessage("Empty response from CoinMarketCap");
    }

    @Test
    void fetchRates_shouldThrowProviderUnavailable_whenStatusIsMissing() {
        mockResponse("{}");

        assertThatThrownBy(() -> provider.fetchRates())
                .isInstanceOf(RatesProviderUnavailableException.class)
                .hasMessage("Empty response from CoinMarketCap");
    }

    @Test
    void fallback_shouldThrowProviderUnavailableExceptionWithOriginalCause() {
        RuntimeException cause = new RuntimeException("Connection failed");

        assertThatThrownBy(() -> provider.fallback(cause))
                .isInstanceOf(RatesProviderUnavailableException.class)
                .hasMessage("Crypto provider unavailable")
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

    private MultiValueMap<String, String> queryOf(RestClient.RequestHeadersUriSpec request) {
        ArgumentCaptor<String> uri = ArgumentCaptor.forClass(String.class);
        verify(request).uri(uri.capture());
        assertThat(uri.getValue()).startsWith(QUOTE_ENDPOINT + "?");
        return UriComponentsBuilder.fromUriString(uri.getValue()).build().getQueryParams();
    }

    private static BigDecimal rateOf(List<CurrencyRate> rates, String symbol) {
        return rates.stream()
                .filter(r -> r.getQuote().equals(symbol))
                .findFirst()
                .orElseThrow()
                .getRate();
    }

    private static String rate(String symbol, String slug, String isActive, double price) {
        return """
                {"id":1,"name":"%1$s","symbol":"%1$s","slug":"%2$s","is_active":%3$s,
                 "quote":[{"id":2790,"symbol":"USD","price":%4$s}]}""".formatted(symbol, slug, isActive, price);
    }

    private static String response(String errorCode, String... coins) {
        return """
                {"status":{"timestamp":"2026-08-13T07:00:00.000Z","error_code":%s,"error_message":null},
                 "data":[%s]}""".formatted(errorCode, String.join(",", coins));
    }
}